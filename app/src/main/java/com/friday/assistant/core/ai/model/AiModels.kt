package com.friday.assistant.core.ai.model

enum class AiProvider(val displayName: String) {
    GROQ("Groq Cloud"),
    GEMINI("Google Gemini"),
    OPENAI_COMPAT("OpenAI-Compatible")
}

data class ModelSpec(
    val id: String,
    val displayName: String,
    val provider: AiProvider,
    val category: String, // "FAST_CHAT", "REASONING", "CODING", "MULTIMODAL"
    val contextWindow: Int,
    val supportsStreaming: Boolean = true
)

data class ChatTurn(
    val role: String, // "system", "user", "assistant"
    val content: String
)

data class AiRequest(
    val messages: List<ChatTurn>,
    val temperature: Double = 0.4,
    val maxTokens: Int = 2048,
    val taskCategory: String = "FAST_CHAT",
    val imageBase64Jpeg: String? = null
)

data class AiResponse(
    val content: String,
    val providerUsed: AiProvider,
    val modelUsed: String,
    val fallbackOccurred: Boolean,
    val latencyMs: Long
)

sealed class StreamEvent {
    data class Token(val text: String) : StreamEvent()
    data class Completed(val response: AiResponse) : StreamEvent()
    data class Error(val message: String) : StreamEvent()
}

object ModelCatalog {
    val defaultModels = listOf(
        ModelSpec("llama-3.3-70b-versatile", "Llama 3.3 70B (Groq)", AiProvider.GROQ, "REASONING", 128000),
        ModelSpec("llama-3.1-8b-instant", "Llama 3.1 8B Instant (Groq)", AiProvider.GROQ, "FAST_CHAT", 128000),
        ModelSpec("qwen-2.5-coder-32b", "Qwen 2.5 Coder 32B (Groq)", AiProvider.GROQ, "CODING", 128000),
        ModelSpec("gemini-2.0-flash", "Gemini 2.0 Flash", AiProvider.GEMINI, "MULTIMODAL", 1000000),
        ModelSpec("gemini-2.5-pro", "Gemini 2.5 Pro", AiProvider.GEMINI, "REASONING", 1000000),
        ModelSpec("custom-openai-model", "Custom OpenAI-Compatible", AiProvider.OPENAI_COMPAT, "FAST_CHAT", 64000)
    )
}
