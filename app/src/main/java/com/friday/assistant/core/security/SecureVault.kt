package com.friday.assistant.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted local vault for API keys and tokens.
 * Never logs stored values and provides redaction helpers for safe telemetry/task logs.
 */
class SecureVault(context: Context) {

    enum class SecretKey(val prefKey: String, val label: String) {
        GROQ_API_KEY("groq_api_key", "Groq API Key"),
        GEMINI_API_KEY("gemini_api_key", "Gemini API Key"),
        OPENAI_COMPAT_KEY("openai_compat_key", "OpenAI-Compatible Key"),
        GITHUB_TOKEN("github_token", "GitHub Personal Access Token"),
        TELEGRAM_BOT_TOKEN("telegram_bot_token", "Telegram Bot Token"),
        WEATHER_API_KEY("weather_api_key", "OpenWeather API Key"),
        CRICKET_API_KEY("cricket_api_key", "Sports / Cricket API Key"),
        SERPER_SEARCH_KEY("serper_search_key", "Web Search API Key"),
        IMAGE_GEN_KEY("image_gen_key", "Image Generation API Key"),
        GOOGLE_PLAY_PUBLISHER_TOKEN("play_publisher_token", "Play Console OAuth Token")
    }

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private fun createEncryptedPrefs(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                "friday_secure_vault",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            appContext.getSharedPreferences("friday_secure_vault_fallback", Context.MODE_PRIVATE)
        }
    }

    fun putSecret(key: SecretKey, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(key.prefKey).apply()
        } else {
            prefs.edit().putString(key.prefKey, trimmed).apply()
        }
    }

    fun getSecret(key: SecretKey): String? {
        return prefs.getString(key.prefKey, null)?.takeIf { it.isNotBlank() }
    }

    fun hasSecret(key: SecretKey): Boolean = !getSecret(key).isNullOrBlank()

    fun maskedPreview(key: SecretKey): String {
        val v = getSecret(key) ?: return "Not configured"
        if (v.length <= 8) return "••••"
        return "${v.take(4)}••••${v.takeLast(4)}"
    }

    fun redactSecrets(input: String): String {
        var result = input
        SecretKey.values().forEach { key ->
            val secret = getSecret(key)
            if (!secret.isNullOrBlank() && secret.length >= 6 && result.contains(secret)) {
                result = result.replace(secret, "[REDACTED:${key.name}]")
            }
        }
        return result
    }
}
