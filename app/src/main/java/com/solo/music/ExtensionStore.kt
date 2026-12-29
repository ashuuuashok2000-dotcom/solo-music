package com.solo.music

import android.content.Context
import org.json.JSONObject

data class SoloExtension(
    val id: String,
    val name: String,
    val version: String,
    val type: String,
    val description: String,
    val license: String,
    val enabled: Boolean,
    val networkApproved: Boolean,
    val manifestJson: String
)

data class ExtensionTheme(
    val id: String,
    val name: String,
    val background: Int,
    val surface: Int,
    val text: Int,
    val muted: Int,
    val accent: Int
)

class ExtensionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("solo_extensions", Context.MODE_PRIVATE)

    fun list(): List<SoloExtension> = prefs.all.entries.mapNotNull { entry ->
        val raw = entry.value as? String ?: return@mapNotNull null
        runCatching { parse(JSONObject(raw), entry.key, raw) }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun installManifest(json: String): SoloExtension {
        require(json.length <= 64 * 1024) { "Extension manifest is too large." }
        val manifest = JSONObject(json)
        validateManifest(manifest)
        val id = manifest.getString("id")
        val previous = prefs.getString(id, null)?.let { JSONObject(it).optBoolean("networkApproved", false) } ?: false
        manifest.put("enabled", true).put("networkApproved", previous)
        val stored = manifest.toString()
        prefs.edit().putString(id, stored).apply()
        return parse(manifest, id, stored)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val manifest = getManifest(id)
        manifest.put("enabled", enabled)
        prefs.edit().putString(id, manifest.toString()).apply()
    }

    fun setNetworkApproved(id: String, approved: Boolean) {
        val manifest = getManifest(id)
        require(manifest.optJSONArray("permissions")?.let { array ->
            (0 until array.length()).any { array.optString(it) == "network_provider" }
        } == true) { "This extension does not request network access." }
        manifest.put("networkApproved", approved)
        prefs.edit().putString(id, manifest.toString()).apply()
    }

    fun remove(id: String) { prefs.edit().remove(id).apply() }

    fun enabledCatalogs(): List<SoloExtension> =
        list().filter { it.enabled && it.networkApproved && it.type == "catalog" }

    fun enabledLyricsProviders(): List<SoloExtension> =
        list().filter { it.enabled && it.networkApproved && it.type == "lyrics" }

    fun themePacks(): List<ExtensionTheme> = list()
        .filter { it.enabled && it.type == "theme" }
        .mapNotNull { extension ->
            runCatching {
                val theme = JSONObject(extension.manifestJson).getJSONObject("theme")
                ExtensionTheme(
                    extension.id, extension.name,
                    parseColor(theme.getString("background")),
                    parseColor(theme.getString("surface")),
                    parseColor(theme.getString("text")),
                    parseColor(theme.getString("muted")),
                    parseColor(theme.getString("accent"))
                )
            }.getOrNull()
        }

    fun manifest(id: String): JSONObject = getManifest(id)

    private fun getManifest(id: String): JSONObject =
        JSONObject(prefs.getString(id, null) ?: error("Extension not found."))

    private fun validateManifest(json: JSONObject) {
        require(json.optInt("manifestVersion") == 1) { "Unsupported extension manifest version." }
        val id = json.optString("id").trim()
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{2,63}"))) { "Invalid extension ID." }
        require(json.optString("name").trim().length in 2..60) { "Extension name must contain 2–60 characters." }
        require(json.optString("version").matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Version must use major.minor.patch." }
        val type = json.optString("type").trim().lowercase()
        require(type in ALLOWED_TYPES) { "Unsupported extension type." }
        require(json.optString("license").isNotBlank()) { "A license identifier is required." }
        val permissions = json.optJSONArray("permissions")
        if (permissions != null) for (i in 0 until permissions.length()) {
            require(permissions.optString(i) in ALLOWED_PERMISSIONS) { "Extension requests an unsupported permission." }
        }
        when (type) {
            "catalog" -> validateNetworkEndpoint(json.optJSONObject("catalog") ?: error("Catalog configuration is required."))
            "lyrics" -> validateNetworkEndpoint(json.optJSONObject("lyrics") ?: error("Lyrics configuration is required."))
            "theme" -> {
                val theme = json.optJSONObject("theme") ?: error("Theme colors are required.")
                listOf("background", "surface", "text", "muted", "accent").forEach {
                    parseColor(theme.getString(it))
                }
            }
        }
        if (type == "catalog" || type == "lyrics") {
            require(permissions?.let { a -> (0 until a.length()).any { a.optString(it) == "network_provider" } } == true) {
                "Network extensions must declare network_provider permission."
            }
        }
    }

    private fun validateNetworkEndpoint(config: JSONObject) {
        val endpoint = config.optString("endpoint")
        val uri = android.net.Uri.parse(endpoint)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank()) { "Provider endpoint must use HTTPS." }
        require(!uri.host!!.equals("localhost", true) && !uri.host!!.endsWith(".local", true)) {
            "Local network endpoints are not allowed."
        }
        require(uri.userInfo == null) { "Provider endpoint cannot contain embedded credentials." }
        require(config.optString("queryParam").matches(Regex("[A-Za-z][A-Za-z0-9_]{0,30}"))) {
            "Invalid query parameter name."
        }
        if (config.has("resultsKey")) require(config.optString("resultsKey").matches(Regex("[A-Za-z0-9_.-]{1,60}")))
    }

    private fun parse(json: JSONObject, key: String, raw: String): SoloExtension {
        val id = json.optString("id")
        require(id == key && id.matches(Regex("[a-z0-9][a-z0-9._-]{2,63}")))
        val type = json.optString("type").lowercase()
        require(type in ALLOWED_TYPES)
        return SoloExtension(
            id, json.optString("name"), json.optString("version"), type,
            json.optString("description"), json.optString("license"),
            json.optBoolean("enabled", true), json.optBoolean("networkApproved", false), raw
        )
    }

    private fun parseColor(value: String): Int {
        require(value.matches(Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?"))) { "Theme colors must be #RRGGBB or #AARRGGBB." }
        return android.graphics.Color.parseColor(value)
    }

    companion object {
        val ALLOWED_TYPES = setOf("catalog", "theme", "lyrics", "metadata", "language", "player")
        val ALLOWED_PERMISSIONS = setOf("network_provider", "read_extension_manifest")
    }
}
