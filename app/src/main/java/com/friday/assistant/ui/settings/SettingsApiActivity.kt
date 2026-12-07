package com.friday.assistant.ui.settings

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.security.SecureVault.SecretKey
import com.friday.assistant.databinding.ActivitySettingsApiBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch

class SettingsApiActivity : BaseFridayActivity() {

    private lateinit var binding: ActivitySettingsApiBinding
    private val languages = listOf("AUTO_HINGLISH", "ENGLISH", "HINDI")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsApiBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.languageSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, languages)
        refreshVaultSummary()

        lifecycleScope.launch {
            val s = locator.preferences.current()
            binding.telegramChatIdEdit.setText(s.telegramChatId)
            binding.languageSpinner.setSelection(languages.indexOf(s.languageMode).coerceAtLeast(0))
            binding.wakeWordSwitch.isChecked = s.wakeWordEnabled
            binding.geminiLiveSwitch.isChecked = getSharedPreferences("karen_gemini_live", MODE_PRIVATE).getBoolean("enabled", false)
            binding.voiceOutputSwitch.isChecked = s.voiceOutputEnabled
            binding.approvalModeSwitch.isChecked = s.approvalAutonomyMode
        }

        binding.btnSaveSettings.setOnClickListener { saveAll() }
    }

    private fun saveAll() {
        val vault = locator.vault
        binding.groqKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.GROQ_API_KEY, it) }
        binding.geminiKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.GEMINI_API_KEY, it) }
        binding.openAiCompatKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.OPENAI_COMPAT_KEY, it) }
        binding.githubTokenEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.GITHUB_TOKEN, it) }
        binding.telegramTokenEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.TELEGRAM_BOT_TOKEN, it) }
        binding.weatherKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.WEATHER_API_KEY, it) }
        binding.serperKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.SERPER_SEARCH_KEY, it) }
        binding.cricketKeyEdit.text.toString().takeIf { it.isNotBlank() }?.let { vault.putSecret(SecretKey.CRICKET_API_KEY, it) }

        getSharedPreferences("karen_gemini_live", MODE_PRIVATE).edit()
            .putBoolean("enabled", binding.geminiLiveSwitch.isChecked).apply()

        lifecycleScope.launch {
            locator.preferences.updateSettings {
                it.copy(
                    telegramChatId = binding.telegramChatIdEdit.text.toString().trim(),
                    languageMode = languages[binding.languageSpinner.selectedItemPosition],
                    wakeWordEnabled = binding.wakeWordSwitch.isChecked,
                    voiceOutputEnabled = binding.voiceOutputSwitch.isChecked,
                    approvalAutonomyMode = binding.approvalModeSwitch.isChecked
                )
            }
            refreshVaultSummary()
            Toast.makeText(this@SettingsApiActivity, "Saved securely to Encrypted Vault & DataStore.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshVaultSummary() {
        val v = locator.vault
        binding.vaultStatusText.text = buildString {
            appendLine("Groq: ${v.maskedPreview(SecretKey.GROQ_API_KEY)} | Gemini: ${v.maskedPreview(SecretKey.GEMINI_API_KEY)}")
            appendLine("GitHub: ${v.maskedPreview(SecretKey.GITHUB_TOKEN)} | Telegram: ${v.maskedPreview(SecretKey.TELEGRAM_BOT_TOKEN)}")
            append("Search: ${v.maskedPreview(SecretKey.SERPER_SEARCH_KEY)} | Weather: ${v.maskedPreview(SecretKey.WEATHER_API_KEY)}")
        }
    }
}
