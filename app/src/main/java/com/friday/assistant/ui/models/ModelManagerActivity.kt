package com.friday.assistant.ui.models

import android.os.Bundle
import android.widget.ArrayAdapter
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.ai.model.AiRequest
import com.friday.assistant.core.ai.model.ChatTurn
import com.friday.assistant.core.ai.model.ModelCatalog
import com.friday.assistant.databinding.ActivityModelManagerBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch

class ModelManagerActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityModelManagerBinding
    private val routes = listOf("AUTO", "GROQ", "GEMINI", "OPENROUTER", "HUGGINGFACE", "OPENAI_COMPAT")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityModelManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.providerRouteSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, routes)

        lifecycleScope.launch {
            val s = locator.preferences.current()
            binding.providerRouteSpinner.setSelection(routes.indexOf(s.primaryProvider).coerceAtLeast(0))
            binding.groqModelEdit.setText(s.groqModel)
            binding.codingModelEdit.setText(s.codingModel)
            binding.geminiModelEdit.setText(s.geminiModel)
            binding.openAiBaseUrlEdit.setText(s.openAiCompatBaseUrl)
            binding.openAiModelEdit.setText(s.openAiCompatModel)
        }

        renderCatalog("Model catalog ready. Configure API keys in Settings. OpenRouter and Hugging Face use the OpenAI-compatible key field; choose their route here.")

        binding.btnSaveModels.setOnClickListener {
            lifecycleScope.launch {
                locator.preferences.updateSettings {
                    it.copy(
                        primaryProvider = routes[binding.providerRouteSpinner.selectedItemPosition],
                        groqModel = binding.groqModelEdit.text.toString().trim().ifBlank { it.groqModel },
                        codingModel = binding.codingModelEdit.text.toString().trim().ifBlank { it.codingModel },
                        geminiModel = binding.geminiModelEdit.text.toString().trim().ifBlank { it.geminiModel },
                        openAiCompatBaseUrl = when (routes[binding.providerRouteSpinner.selectedItemPosition]) {\n                            "OPENROUTER" -> "https://openrouter.ai/api/v1"\n                            "HUGGINGFACE" -> "https://router.huggingface.co/v1"\n                            else -> binding.openAiBaseUrlEdit.text.toString().trim().ifBlank { it.openAiCompatBaseUrl }\n                        },
                        openAiCompatModel = binding.openAiModelEdit.text.toString().trim().ifBlank { it.openAiCompatModel }
                    )
                }
                renderCatalog("Saved model routing configuration.")
            }
        }

        binding.btnTestModelRoute.setOnClickListener {
            renderCatalog("Testing configured AI providers with live health ping...")
            lifecycleScope.launch {
                val res = locator.modelRouter.complete(
                    AiRequest(
                        messages = listOf(ChatTurn("user", "Reply with exactly: FRIDAY ROUTER OK")),
                        maxTokens = 32
                    )
                )
                res.fold(
                    onSuccess = { r ->
                        renderCatalog("SUCCESS via ${r.providerUsed.displayName} (${r.modelUsed}) in ${r.latencyMs}ms (fallback=${r.fallbackOccurred}):\n${r.content}")
                    },
                    onFailure = { e ->
                        renderCatalog("PING FAILED:\n${e.message}")
                    }
                )
            }
        }
    }

    private fun renderCatalog(status: String) {
        binding.modelCatalogText.text = buildString {
            appendLine(status)
            appendLine()
            appendLine("Providers: Groq • Google Gemini • OpenRouter • Hugging Face Inference Providers • custom OpenAI-compatible")\n            appendLine("OpenRouter endpoint: https://openrouter.ai/api/v1")\n            appendLine("Hugging Face endpoint: https://router.huggingface.co/v1")\n            appendLine("Use a model ID supported by the selected provider; availability and free limits depend on your account.")\n            appendLine()\n            appendLine("Supported Cloud Catalog (lightweight 4GB-RAM friendly):")
            ModelCatalog.defaultModels.forEach { m ->
                appendLine("• ${m.displayName} [${m.category}] — ${m.id}")
            }
        }
    }
}
