package com.friday.assistant.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.fridayDataStore: DataStore<Preferences> by preferencesDataStore(name = "friday_settings")

data class FridayUserSettings(
    val activePersonaId: String = "KAREN",
    val primaryProvider: String = "AUTO", // AUTO, GROQ, GEMINI, OPENAI_COMPAT
    val groqModel: String = "llama-3.3-70b-versatile",
    val geminiModel: String = "gemini-2.0-flash",
    val codingModel: String = "llama-3.3-70b-versatile",
    val openAiCompatBaseUrl: String = "https://api.groq.com/openai/v1",
    val openAiCompatModel: String = "llama-3.3-70b-versatile",
    val languageMode: String = "AUTO_HINGLISH", // AUTO_HINGLISH, ENGLISH, HINDI
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "hey karen",
    val continuousConversation: Boolean = true,
    val bargeInEnabled: Boolean = true,
    val voiceOutputEnabled: Boolean = true,
    val voiceRate: Float = 1.02f,
    val voicePitch: Float = 1.0f,
    val voiceStyle: String = "FEMALE_CRISP",
    val approvalAutonomyMode: Boolean = true,
    val floatingOrbEnabled: Boolean = false,
    val telegramChatId: String = "",
    val remoteBridgeUrl: String = ""
)

class FridayPreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_PERSONA = stringPreferencesKey("active_persona")
        val PRIMARY_PROVIDER = stringPreferencesKey("primary_provider")
        val GROQ_MODEL = stringPreferencesKey("groq_model")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val CODING_MODEL = stringPreferencesKey("coding_model")
        val OPENAI_BASE_URL = stringPreferencesKey("openai_base_url")
        val OPENAI_MODEL = stringPreferencesKey("openai_model")
        val LANGUAGE_MODE = stringPreferencesKey("language_mode")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_PHRASE = stringPreferencesKey("wake_word_phrase")
        val CONTINUOUS_CONVERSATION = booleanPreferencesKey("continuous_conversation")
        val BARGE_IN_ENABLED = booleanPreferencesKey("barge_in_enabled")
        val VOICE_OUTPUT_ENABLED = booleanPreferencesKey("voice_output_enabled")
        val VOICE_RATE = floatPreferencesKey("voice_rate")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val VOICE_STYLE = stringPreferencesKey("voice_style")
        val APPROVAL_MODE = booleanPreferencesKey("approval_mode")
        val FLOATING_ORB = booleanPreferencesKey("floating_orb")
        val TELEGRAM_CHAT_ID = stringPreferencesKey("telegram_chat_id")
        val REMOTE_BRIDGE_URL = stringPreferencesKey("remote_bridge_url")
    }

    val settingsFlow: Flow<FridayUserSettings> = context.fridayDataStore.data.map { prefs ->
        FridayUserSettings(
            activePersonaId = (prefs[Keys.ACTIVE_PERSONA] ?: "KAREN").let { id -> if (id in setOf("FRIDAY", "JARVIS", "EDITH", "ISHA")) "KAREN" else id },
            primaryProvider = prefs[Keys.PRIMARY_PROVIDER] ?: "AUTO",
            groqModel = prefs[Keys.GROQ_MODEL] ?: "llama-3.3-70b-versatile",
            geminiModel = prefs[Keys.GEMINI_MODEL] ?: "gemini-2.0-flash",
            codingModel = prefs[Keys.CODING_MODEL] ?: "llama-3.3-70b-versatile",
            openAiCompatBaseUrl = prefs[Keys.OPENAI_BASE_URL] ?: "https://api.groq.com/openai/v1",
            openAiCompatModel = prefs[Keys.OPENAI_MODEL] ?: "llama-3.3-70b-versatile",
            languageMode = prefs[Keys.LANGUAGE_MODE] ?: "AUTO_HINGLISH",
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            wakeWordPhrase = prefs[Keys.WAKE_WORD_PHRASE] ?: "hey karen",
            continuousConversation = prefs[Keys.CONTINUOUS_CONVERSATION] ?: true,
            bargeInEnabled = prefs[Keys.BARGE_IN_ENABLED] ?: true,
            voiceOutputEnabled = prefs[Keys.VOICE_OUTPUT_ENABLED] ?: true,
            voiceRate = prefs[Keys.VOICE_RATE] ?: 1.02f,
            voicePitch = prefs[Keys.VOICE_PITCH] ?: 1.0f,
            voiceStyle = prefs[Keys.VOICE_STYLE] ?: "FEMALE_CRISP",
            approvalAutonomyMode = prefs[Keys.APPROVAL_MODE] ?: true,
            floatingOrbEnabled = prefs[Keys.FLOATING_ORB] ?: false,
            telegramChatId = prefs[Keys.TELEGRAM_CHAT_ID] ?: "",
            remoteBridgeUrl = prefs[Keys.REMOTE_BRIDGE_URL] ?: ""
        )
    }

    suspend fun current(): FridayUserSettings = settingsFlow.first()

    suspend fun setActivePersona(personaId: String) {
        context.fridayDataStore.edit { it[Keys.ACTIVE_PERSONA] = personaId }
    }

    suspend fun updateSettings(transform: (FridayUserSettings) -> FridayUserSettings) {
        val updated = transform(current())
        context.fridayDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_PERSONA] = updated.activePersonaId
            prefs[Keys.PRIMARY_PROVIDER] = updated.primaryProvider
            prefs[Keys.GROQ_MODEL] = updated.groqModel
            prefs[Keys.GEMINI_MODEL] = updated.geminiModel
            prefs[Keys.CODING_MODEL] = updated.codingModel
            prefs[Keys.OPENAI_BASE_URL] = updated.openAiCompatBaseUrl
            prefs[Keys.OPENAI_MODEL] = updated.openAiCompatModel
            prefs[Keys.LANGUAGE_MODE] = updated.languageMode
            prefs[Keys.WAKE_WORD_ENABLED] = updated.wakeWordEnabled
            prefs[Keys.WAKE_WORD_PHRASE] = updated.wakeWordPhrase
            prefs[Keys.CONTINUOUS_CONVERSATION] = updated.continuousConversation
            prefs[Keys.BARGE_IN_ENABLED] = updated.bargeInEnabled
            prefs[Keys.VOICE_OUTPUT_ENABLED] = updated.voiceOutputEnabled
            prefs[Keys.VOICE_RATE] = updated.voiceRate
            prefs[Keys.VOICE_PITCH] = updated.voicePitch
            prefs[Keys.VOICE_STYLE] = updated.voiceStyle
            prefs[Keys.APPROVAL_MODE] = updated.approvalAutonomyMode
            prefs[Keys.FLOATING_ORB] = updated.floatingOrbEnabled
            prefs[Keys.TELEGRAM_CHAT_ID] = updated.telegramChatId
            prefs[Keys.REMOTE_BRIDGE_URL] = updated.remoteBridgeUrl
        }
    }
}
