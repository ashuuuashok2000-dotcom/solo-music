package com.solo.music

import android.content.Context
import org.json.JSONObject

data class SoloExtension(
    val id: String, val name: String, val version: String, val type: String,
    val description: String, val license: String, val enabled: Boolean
)

/** Declarative JSON extensions only; downloaded executable code is never loaded. */
class ExtensionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("solo_extensions", Context.MODE_PRIVATE)

    fun list(): List<SoloExtension> = prefs.all.entries.mapNotNull { entry ->
        val raw = entry.value as? String ?: return@mapNotNull null
        runCatching { parse(JSONObject(raw), entry.key) }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun installManifest(json: String): SoloExtension {
        require(json.length <= 64 * 1024) { "Extension manifest is too large." }
        val manifest = JSONObject(json)
        require(manifest.optInt("manifestVersion") == 1) { "Unsupported extension manifest version." }
        val id = manifest.optString("id").trim()
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{2,63}"))) { "Invalid extension ID." }
        val name = manifest.optString("name").trim()
        require(name.length in 2..60) { "Extension name must contain 2–60 characters." }
        val version = manifest.optString("version").trim()
        require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Version must use major.minor.patch." }
        val type = manifest.optString("type").trim().lowercase()
        require(type in ALLOWED_TYPES) { "Unsupported extension type." }
        val license = manifest.optString("license").trim()
        require(license.isNotBlank() && license.length <= 80) { "A license identifier is required." }
        val permissions = manifest.optJSONArray("permissions")
        if (permissions != null) for (i in 0 until permissions.length()) {
            require(permissions.optString(i) in ALLOWED_PERMISSIONS) { "Extension requests an unsupported permission." }
        }
        val parsed = parse(manifest, id)
        prefs.edit().putString(id, manifest.put("enabled", true).toString()).apply()
        return parsed.copy(enabled = true)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val raw = prefs.getString(id, null) ?: error("Extension not found.")
        prefs.edit().putString(id, JSONObject(raw).put("enabled", enabled).toString()).apply()
    }

    fun remove(id: String) { prefs.edit().remove(id).apply() }

    private fun parse(json: JSONObject, key: String): SoloExtension {
        val id = json.optString("id")
        require(id == key && id.matches(Regex("[a-z0-9][a-z0-9._-]{2,63}")))
        val type = json.optString("type").lowercase()
        require(type in ALLOWED_TYPES)
        return SoloExtension(id, json.optString("name"), json.optString("version"), type,
            json.optString("description"), json.optString("license"), json.optBoolean("enabled", true))
    }

    companion object {
        val ALLOWED_TYPES = setOf("catalog", "theme", "lyrics", "metadata", "language", "player")
        val ALLOWED_PERMISSIONS = setOf("network_provider", "read_extension_manifest")
    }
}
