package com.solo.music

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class LocalProfile(val username: String, val avatarUri: String, val hasPassword: Boolean)

class LocalProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("solo_local_profile", Context.MODE_PRIVATE)

    fun profile(): LocalProfile? {
        val username = prefs.getString("username", null)?.trim().orEmpty()
        if (username.isBlank()) return null
        return LocalProfile(username, prefs.getString("avatar_uri", "").orEmpty(),
            !prefs.getString("password_hash", null).isNullOrBlank())
    }

    fun save(username: String, avatarUri: String, password: CharArray? = null) {
        val clean = username.trim()
        require(clean.length in 3..24) { "Username must contain 3–24 characters." }
        require(clean.matches(Regex("[A-Za-z0-9_ .-]+"))) { "Use letters, numbers, spaces, dot, dash or underscore." }
        val editor = prefs.edit().putString("username", clean).putString("avatar_uri", avatarUri)
        if (password != null && password.isNotEmpty()) {
            require(password.size >= 6) { "Password must be at least 6 characters." }
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            editor.putString("password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("password_hash", Base64.encodeToString(derive(password, salt), Base64.NO_WRAP))
        }
        editor.apply()
    }

    fun verifyPassword(password: CharArray): Boolean {
        val saltText = prefs.getString("password_salt", null) ?: return false
        val hashText = prefs.getString("password_hash", null) ?: return false
        return runCatching {
            derive(password, Base64.decode(saltText, Base64.NO_WRAP))
                .contentEquals(Base64.decode(hashText, Base64.NO_WRAP))
        }.getOrDefault(false)
    }

    fun hasProfile(): Boolean = profile() != null

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, 120_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
    }
}
