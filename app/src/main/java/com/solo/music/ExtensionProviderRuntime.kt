package com.solo.music

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async

data class ExtensionLyrics(
    val text: String,
    val provider: String,
    val license: String,
    val licenseUrl: String
)

class ExtensionProviderRuntime {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun searchCatalogs(query: String, extensions: List<SoloExtension>): Pair<List<MusicTrack>, List<String>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.coroutineScope {
                val providerScope = this
                val tasks = extensions.map { extension ->
                    providerScope.async {
                        extension.name to runCatching { searchOne(query, extension) }
                    }
                }
                val tracks = mutableListOf<MusicTrack>()
                val errors = mutableListOf<String>()
                tasks.forEach { task ->
                    val (name, result) = task.await()
                    result.onSuccess { tracks += it }.onFailure { errors += "$name: ${it.message ?: "provider unavailable"}" }
                }
                tracks to errors
            }
        }

    fun fetchLicensedLyrics(extension: SoloExtension, track: MusicTrack): ExtensionLyrics {
        require(extension.type == "lyrics" && extension.enabled && extension.networkApproved) {
            "Lyrics provider is not enabled or approved."
        }
        val root = JSONObject(extension.manifestJson)
        val config = root.getJSONObject("lyrics")
        val query = "${track.title} ${track.creator}".trim()
        val response = requestJson(config, query)
        val fields = config.optJSONObject("fields") ?: JSONObject()
        val lyrics = response.optString(fields.optString("lyrics", "lyrics")).trim()
        val license = response.optString(fields.optString("license", "license")).trim()
        val licenseUrl = response.optString(fields.optString("licenseUrl", "license_url")).trim()
        require(lyrics.isNotBlank() && lyrics.length <= 30_000) { "No licensed lyrics were returned." }
        require(isReusableLicense(license) && isHttps(licenseUrl)) {
            "The provider did not return a supported reusable lyrics license."
        }
        return ExtensionLyrics(lyrics, extension.name, license, licenseUrl)
    }

    private fun searchOne(query: String, extension: SoloExtension): List<MusicTrack> {
        val root = JSONObject(extension.manifestJson)
        val config = root.getJSONObject("catalog")
        val response = requestJson(config, query)
        val rows = findArray(response, config.optString("resultsKey", "results")) ?: return emptyList()
        val fields = config.optJSONObject("fields") ?: JSONObject()
        fun field(name: String, fallback: String): String = fields.optString(name, fallback)
        val output = mutableListOf<MusicTrack>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val id = row.optString(field("id", "id")).trim()
            val title = row.optString(field("title", "title")).trim()
            val creator = row.optString(field("creator", "artist")).trim()
            val audioUrl = row.optString(field("audioUrl", "audio_url")).trim()
            val license = row.optString(field("license", "license")).trim()
            val licenseUrl = row.optString(field("licenseUrl", "license_url")).trim()
            val landingUrl = row.optString(field("landingUrl", "url")).trim()
            if (id.isBlank() || title.isBlank() || !isHttps(audioUrl)) continue
            if (!isReusableLicense(license) || !isHttps(licenseUrl)) continue
            if (landingUrl.isNotBlank() && !isHttps(landingUrl)) continue
            output += MusicTrack(
                id = "extension:${extension.id}:$id",
                title = title.take(180),
                creator = creator.ifBlank { "Unknown creator" }.take(120),
                audioUrl = audioUrl,
                source = extension.name,
                license = license.take(100),
                licenseUrl = licenseUrl,
                landingUrl = landingUrl,
                album = row.optString(field("album", "album")).take(180),
                language = row.optString(field("language", "language")).take(40),
                searchAliases = row.optString(field("searchAliases", "aliases")).take(500),
                tags = row.optString(field("tags", "tags")).take(500)
            )
        }
        return output
    }

    private fun requestJson(config: JSONObject, query: String): JSONObject {
        val endpoint = config.getString("endpoint")
        val parsed = endpoint.toHttpUrlOrNull() ?: error("Invalid provider endpoint.")
        require(parsed.isHttps && !isPrivateHost(parsed.host)) { "Only public HTTPS provider endpoints are allowed." }
        val queryParam = config.optString("queryParam", "q")
        val url = parsed.newBuilder().addQueryParameter(queryParam, query.take(160)).build()
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "SoloMusic/1.0").get().build()
        return client.newCall(request).execute().use { response ->
            require(response.code in 200..299) { "Provider HTTP ${response.code}." }
            require(response.request.url.host == parsed.host()) { "Provider redirect host changed." }
            val body = response.body?.string() ?: error("Empty provider response.")
            require(body.length <= 1_500_000) { "Provider response is too large." }
            JSONObject(body)
        }
    }

    private fun findArray(root: JSONObject, path: String): JSONArray? {
        var current: Any = root
        for (part in path.split('.').filter { it.isNotBlank() }) {
            current = when (current) {
                is JSONObject -> current.opt(part) ?: return null
                else -> return null
            }
        }
        return current as? JSONArray
    }

    private fun isReusableLicense(value: String): Boolean {
        val normalized = value.lowercase().replace('_', '-').replace(" ", "")
        if (normalized.contains("nc") || normalized.contains("nd")) return false
        return normalized.contains("cc-by-sa") || normalized.contains("ccby-sa") ||
            normalized.contains("cc-by") || normalized.contains("ccby") ||
            normalized.contains("cc0") || normalized.contains("pdm") ||
            normalized.contains("publicdomain") || normalized.contains("public domain")
    }

    private fun isHttps(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        return url.isHttps && !isPrivateHost(url.host)
    }

    private fun isPrivateHost(host: String): Boolean {
        val value = host.lowercase()
        if (value == "localhost" || value.endsWith(".local") || value.endsWith(".internal")) return true
        if (value.matches(Regex("[0-9.]+")) || value.contains(':')) return true
        return false
    }
}
