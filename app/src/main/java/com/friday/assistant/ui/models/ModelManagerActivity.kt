package com.friday.assistant.ui.models

import android.os.Bundle
import android.widget.ArrayAdapter
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.ai.model.AiRequest
import com.friday.assistant.core.ai.model.ChatTurn
import com.friday.assistant.core.ai.model.ModelCatalog
import com.friday.assistant.core.security.SecureVault
import com.friday.assistant.databinding.ActivityModelManagerBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ModelManagerActivity : BaseFridayActivity() {
    private lateinit var binding: ActivityModelManagerBinding
    private val routes = listOf("AUTO", "GROQ", "GEMINI", "OPENROUTER", "HUGGINGFACE", "OPENAI_COMPAT")
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityModelManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.providerRouteSpinner.adapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, routes)

        lifecycleScope.launch {
            val s = locator.preferences.current()
            binding.providerRouteSpinner.setSelection(routes.indexOf(s.primaryProvider).coerceAtLeast(0))
            binding.groqModelEdit.setText(s.groqModel)
            binding.codingModelEdit.setText(s.codingModel)
            binding.geminiModelEdit.setText(s.geminiModel)
            binding.openAiBaseUrlEdit.setText(s.openAiCompatBaseUrl)
            binding.openAiModelEdit.setText(s.openAiCompatModel)
        }

        renderCatalog("KAREN cloud model router ready. Add provider keys in Settings, then refresh models.")
        binding.btnSaveModels.setOnClickListener {
            lifecycleScope.launch {
                val selected = routes[binding.providerRouteSpinner.selectedItemPosition]
                val baseUrl = when (selected) {
                    "OPENROUTER" -> "https://openrouter.ai/api/v1"
                    "HUGGINGFACE" -> "https://router.huggingface.co/v1"
                    else -> binding.openAiBaseUrlEdit.text.toString().trim()
                        .ifBlank { "https://api.groq.com/openai/v1" }
                }
                locator.preferences.updateSettings {
                    it.copy(
                        primaryProvider = selected,
                        groqModel = binding.groqModelEdit.text.toString().trim().ifBlank { it.groqModel },
                        codingModel = binding.codingModelEdit.text.toString().trim().ifBlank { it.codingModel },
                        geminiModel = binding.geminiModelEdit.text.toString().trim().ifBlank { it.geminiModel },
                        openAiCompatBaseUrl = baseUrl,
                        openAiCompatModel = binding.openAiModelEdit.text.toString().trim()
                            .ifBlank { it.openAiCompatModel }
                    )
                }
                renderCatalog("Saved routing: $selected. API key remains encrypted in Settings.")
            }
        }

        binding.btnTestModelRoute.setOnClickListener {
            renderCatalog("Testing selected route and fallback...")
            lifecycleScope.launch {
                val result = locator.modelRouter.complete(
                    AiRequest(messages = listOf(ChatTurn("user", "Reply exactly: KAREN ROUTER OK")), maxTokens = 32)
                )
                result.fold(
                    { renderCatalog("SUCCESS: ${it.providerUsed.displayName} / ${it.modelUsed} • ${it.latencyMs}ms\n${it.content}") },
                    { renderCatalog("TEST FAILED: ${it.message}") }
                )
            }
        }

        binding.btnRefreshModels.setOnClickListener {
            renderCatalog("Fetching available model IDs from selected provider…")
            lifecycleScope.launch {
                val message = refreshModels()
                renderCatalog(message)
            }
        }
    }

    private suspend fun refreshModels(): String = withContext(Dispatchers.IO) {
        val settings = locator.preferences.current()
        val selected = settings.primaryProvider
        val (baseUrl, key) = when (selected) {
            "OPENROUTER" -> "https://openrouter.ai/api/v1" to
                locator.vault.getSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY)
            "HUGGINGFACE" -> "https://router.huggingface.co/v1" to
                locator.vault.getSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY)
            "GROQ" -> "https://api.groq.com/openai/v1" to
                locator.vault.getSecret(SecureVault.SecretKey.GROQ_API_KEY)
            "OPENAI_COMPAT" -> settings.openAiCompatBaseUrl to
                locator.vault.getSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY)
            else -> return@withContext "Choose Groq, OpenRouter, Hugging Face, or OpenAI-Compatible to refresh that provider's model list."
        }
        if (key.isNullOrBlank()) return@withContext "API key missing. Add the selected provider key in Settings & API Vault."
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}/models")
            .header("Authorization", "Bearer $key").get().build()
        try {
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) return@withContext "Model refresh failed (HTTP ${response.code}): ${raw.take(220)}"
                val ids = JSONObject(raw).optJSONArray("data")
                if (ids == null || ids.length() == 0) return@withContext "Provider responded, but did not return a model list. Enter a supported model ID manually."
                val models = (0 until ids.length()).mapNotNull { ids.optJSONObject(it)?.optString("id") }
                    .filter { it.isNotBlank() }.distinct().take(80)
                "Fetched ${models.size} model IDs from $selected:\n" + models.joinToString("\n") { "• $it" } +
                    "\n\nCopy a model ID into the model field above and save. Provider availability and free limits vary by account."
            }
        } catch (e: Exception) {
            "Model refresh error: ${e.message ?: "Network error"}"
        }
    }

    private fun renderCatalog(status: String) {
        binding.modelCatalogText.text = buildString {
            appendLine(status)
            appendLine()
            appendLine("Cloud providers: Groq • Gemini • OpenRouter • Hugging Face • custom OpenAI-compatible")
            appendLine("OpenRouter: https://openrouter.ai/api/v1")
            appendLine("Hugging Face: https://router.huggingface.co/v1")
            appendLine("Built-in starter models:")
            ModelCatalog.defaultModels.forEach { appendLine("• ${it.displayName} — ${it.id}") }
        }
    }
}
