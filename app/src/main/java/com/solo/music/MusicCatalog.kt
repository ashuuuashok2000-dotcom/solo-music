package com.solo.music

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

data class MusicTrack(
    val id: String,
    val title: String,
    val creator: String,
    val audioUrl: String,
    val source: String,
    val license: String,
    val licenseUrl: String,
    val landingUrl: String,
    val album: String = "",
    val language: String = "",
    val searchAliases: String = "",
    val tags: String = ""
)

class MusicCatalog {
    private val extensionRuntime = ExtensionProviderRuntime()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SoloMusic/1.0 (Android)")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.string() ?: error("Empty response")
        }
    }

    fun searchOpenverse(query: String): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = JSONObject(get("https://api.openverse.org/v1/audio/?q=$encoded&page_size=20&mature=false&category=music"))
        val items = json.optJSONArray("results") ?: return emptyList()
        val tracks = mutableListOf<MusicTrack>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val license = item.optString("license").lowercase()
            val isOpenLicense = license == "by" || license == "by-sa" ||
                license == "cc0" || license == "pdm" || license == "publicdomain"
            val audioUrl = item.optString("url")
            if (!isOpenLicense || !audioUrl.startsWith("https://")) continue
            tracks += MusicTrack(
                id = "openverse:${item.optString("id")}",
                title = item.optString("title").ifBlank { "Untitled audio" },
                creator = item.optString("creator").ifBlank { "Unknown creator" },
                audioUrl = audioUrl,
                source = "Openverse · ${item.optString("provider").ifBlank { item.optString("source") }}",
                license = "CC ${license.uppercase()}",
                licenseUrl = item.optString("license_url"),
                landingUrl = item.optString("foreign_landing_url"),
                album = item.optJSONObject("audio_set")?.optString("title").orEmpty(),
                language = item.optString("language"),
                searchAliases = item.optString("title"),
                tags = (0 until (item.optJSONArray("tags")?.length() ?: 0))
                    .mapNotNull { item.optJSONArray("tags")?.optJSONObject(it)?.optString("name") }
                    .joinToString(" ")
            )
        }
        return tracks
    }

    suspend fun searchInternetArchive(query: String): List<MusicTrack> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val cleanQuery = query.trim().take(120)
            if (cleanQuery.isBlank()) return@withContext emptyList()

            val tokens = cleanQuery.split(Regex("\\s+"))
                .map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }
                .filter { it.length > 1 }.distinct().take(6)
            val tokenClause = if (tokens.isEmpty()) "" else {
                val joined = tokens.joinToString(" AND ") { "\"$it\"" }
                " OR title:($joined) OR creator:($joined) OR subject:($joined)"
            }
            val luceneQuery = "mediatype:audio AND (title:\"$cleanQuery\" OR creator:\"$cleanQuery\"$tokenClause)"
            val searchUrl = okhttp3.HttpUrl.Builder()
                .scheme("https").host("archive.org")
                .addPathSegments("advancedsearch.php")
                .addQueryParameter("q", luceneQuery)
                .addQueryParameter("fl[]", "identifier")
                .addQueryParameter("fl[]", "title")
                .addQueryParameter("fl[]", "creator")
                .addQueryParameter("fl[]", "licenseurl")
                .addQueryParameter("fl[]", "rights")
                .addQueryParameter("rows", "30")
                .addQueryParameter("page", "1")
                .addQueryParameter("output", "json")
                .build()

            val json = JSONObject(get(searchUrl.toString()))
            val docs = json.optJSONObject("response")?.optJSONArray("docs") ?: return@withContext emptyList()
            val candidates = mutableListOf<JSONObject>()
            for (i in 0 until docs.length()) {
                val item = docs.optJSONObject(i) ?: continue
                val identifier = item.optString("identifier").trim()
                val licenseUrl = item.optString("licenseurl").lowercase()
                val rights = item.optString("rights").lowercase()
                val reusable = rights.contains("public domain") ||
                    licenseUrl.contains("creativecommons.org/licenses/by/") ||
                    licenseUrl.contains("creativecommons.org/licenses/by-sa/") ||
                    licenseUrl.contains("creativecommons.org/publicdomain/zero/") ||
                    licenseUrl.contains("creativecommons.org/publicdomain/mark/")
                if (identifier.isNotBlank() && reusable) candidates += item
                if (candidates.size >= 10) break
            }

            coroutineScope {
                candidates.map { item ->
                    async {
                        withTimeoutOrNull(16_000) {
                            runCatching {
                                val identifier = item.optString("identifier").trim()
                                val metadata = JSONObject(get("https://archive.org/metadata/$identifier"))
                                val meta = metadata.optJSONObject("metadata") ?: return@runCatching null
                                val licenseUrl = meta.optString("licenseurl").ifBlank {
                                    meta.optString("license_url").ifBlank { item.optString("licenseurl") }
                                }
                                val rights = meta.optString("rights")
                                val licenseText = meta.optString("license").ifBlank { rights }
                                val normalized = licenseUrl.lowercase()
                                val rightsLower = rights.lowercase()
                                val isOpenLicense = normalized.contains("creativecommons.org/licenses/by/") ||
                                    normalized.contains("creativecommons.org/licenses/by-sa/") ||
                                    normalized.contains("creativecommons.org/publicdomain/zero/") ||
                                    normalized.contains("creativecommons.org/publicdomain/mark/") ||
                                    rightsLower.contains("public domain")
                                if (!isOpenLicense) return@runCatching null

                                val files = metadata.optJSONArray("files") ?: return@runCatching null
                                var audioUrl: String? = null
                                for (j in 0 until files.length()) {
                                    val file = files.optJSONObject(j) ?: continue
                                    val name = file.optString("name")
                                    val format = file.optString("format").lowercase()
                                    val supported = format.contains("mp3") || format.contains("ogg") ||
                                        format.contains("mpeg") || format.contains("flac") ||
                                        name.endsWith(".mp3", true) || name.endsWith(".ogg", true) ||
                                        name.endsWith(".m4a", true) || name.endsWith(".opus", true) ||
                                        name.endsWith(".flac", true)
                                    if (supported && name.isNotBlank() && !name.contains("__ia_thumb")) {
                                        val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                                        audioUrl = "https://archive.org/download/$identifier/$encodedName"
                                        break
                                    }
                                }
                                val playableUrl = audioUrl ?: return@runCatching null
                                MusicTrack(
                                    id = "archive:$identifier",
                                    title = item.optString("title").ifBlank { identifier },
                                    creator = item.optString("creator").ifBlank { "Unknown creator" },
                                    audioUrl = playableUrl,
                                    source = "Internet Archive",
                                    license = licenseText.ifBlank { "Verified open license" },
                                    licenseUrl = licenseUrl,
                                    landingUrl = "https://archive.org/details/$identifier",
                                    album = meta.optString("album"),
                                    language = meta.optString("language"),
                                    searchAliases = meta.optString("title"),
                                    tags = meta.optString("subject")
                                )
                            }.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }

    fun searchWikimediaCommons(query: String): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&generator=search&gsrnamespace=6&gsrlimit=20&gsrsearch=$encoded%20filetype%3Aaudio&prop=imageinfo&iiprop=url%7Cmime%7Cextmetadata"
        val json = JSONObject(get(url))
        val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        val tracks = mutableListOf<MusicTrack>()
        for (i in 0 until pages.length()) {
            val page = pages.optJSONObject(i) ?: continue
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mime = info.optString("mime").lowercase()
            val audioUrl = info.optString("url")
            if (!mime.startsWith("audio/") || !audioUrl.startsWith("https://")) continue
            val metadata = info.optJSONObject("extmetadata") ?: continue
            fun metadataValue(key: String): String {
                val raw = metadata.optJSONObject(key)?.optString("value").orEmpty()
                return android.text.Html.fromHtml(raw).toString().trim()
            }
            val licenseName = metadataValue("LicenseShortName")
            val licenseLower = licenseName.lowercase()
            val allowed = licenseLower.matches(Regex("""cc by(?:-sa)?(?:\s|$).*""")) || licenseLower.contains("cc0") || licenseLower.contains("public domain")
            if (!allowed) continue
            val title = page.optString("title").removePrefix("File:").ifBlank { "Untitled audio" }
            val creator = metadataValue("Artist").ifBlank { "Unknown creator" }
            tracks += MusicTrack(
                id = "wikimedia:" + page.optString("pageid"),
                title = title,
                creator = creator,
                audioUrl = audioUrl,
                source = "Wikimedia Commons",
                license = licenseName.ifBlank { "Verified open license" },
                licenseUrl = metadataValue("LicenseUrl"),
                landingUrl = info.optString("descriptionurl"),
                language = metadataValue("Language"),
                searchAliases = title,
                tags = metadataValue("Categories")
            )
        }
        return tracks
    }

    suspend fun search(query: String, extensions: List<SoloExtension> = emptyList()): Pair<List<MusicTrack>, List<String>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            coroutineScope {
                val openverse = async { runCatching { searchOpenverse(query) } }
                val archive = async { runCatching { searchInternetArchive(query) } }
                val commons = async { runCatching { searchWikimediaCommons(query) } }
                val results = mutableListOf<MusicTrack>()
                val errors = mutableListOf<String>()
                listOf(
                    "Openverse" to openverse.await(),
                    "Internet Archive" to archive.await(),
                    "Wikimedia Commons" to commons.await()
                ).forEach { (source, outcome) ->
                    outcome.onSuccess { results += it }
                        .onFailure { errors += "$source: ${it.message ?: "unavailable"}" }
                }
                val (extensionTracks, extensionErrors) = extensionRuntime.searchCatalogs(query, extensions)
                results += extensionTracks
                errors += extensionErrors
                SearchRanking.rank(query, results) to errors
            }
        }
}
