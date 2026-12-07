package com.friday.assistant.core.ai

import com.friday.assistant.core.ai.model.AiRequest
import com.friday.assistant.core.ai.model.AiResponse
import com.friday.assistant.core.ai.model.ChatTurn
import com.friday.assistant.core.ai.model.StreamEvent
import com.friday.assistant.core.memory.MemoryEngine
import com.friday.assistant.data.local.dao.ConversationDao
import com.friday.assistant.data.preferences.FridayPreferences
import kotlinx.coroutines.flow.Flow

/**
 * Central AI Brain assembling persona instructions, Hindi/Hinglish/multilingual directives,
 * long-term Room memory context, and recent conversation history.
 */
class AiBrain(
    private val router: ModelRouter,
    private val memoryEngine: MemoryEngine,
    private val conversationDao: ConversationDao,
    private val preferences: FridayPreferences
) {
    suspend fun streamReply(
        conversationId: Long,
        userText: String,
        imageBase64Jpeg: String? = null
    ): Flow<StreamEvent> {
        val settings = preferences.current()
        val persona = PersonaRegistry.getById(settings.activePersonaId)
        val memoryBlock = memoryEngine.buildMemoryContextBlock(userText)
        val history = conversationDao.getRecentMessages(conversationId, 12).reversed()

        val languageInstruction = when (settings.languageMode) {
            "HINDI" -> "Respond naturally in Hindi (Devanagari or clear Hindi phrasing matching the user)."
            "ENGLISH" -> "Respond in clear, concise English."
            else -> "Detect the user's language (English, Hindi, or Hinglish) and reply naturally in the exact same style."
        }

        val systemPrompt = buildString {
            appendLine(persona.systemPrompt)
            appendLine()
            appendLine("[LANGUAGE DIRECTIVE]")
            appendLine(languageInstruction)
            if (memoryBlock.isNotBlank()) {
                appendLine()
                appendLine(memoryBlock)
            }
        }

        val turns = mutableListOf(ChatTurn("system", systemPrompt))
        history.forEach { msg ->
            val role = if (msg.role == "assistant") "assistant" else "user"
            turns.add(ChatTurn(role, msg.content))
        }
        if (history.lastOrNull()?.content != userText) {
            turns.add(ChatTurn("user", userText))
        }

        return router.stream(
            AiRequest(
                messages = turns,
                temperature = if (persona.id == "EDITH") 0.25 else 0.5,
                maxTokens = 2048,
                taskCategory = if (persona.id == "EDITH") "CODING" else "FAST_CHAT",
                imageBase64Jpeg = imageBase64Jpeg
            )
        )
    }

    suspend fun completeTaskPrompt(
        systemPrompt: String,
        userPrompt: String,
        taskCategory: String = "REASONING",
        temperature: Double = 0.25,
        maxTokens: Int = 3200
    ): Result<AiResponse> {
        return router.complete(
            AiRequest(
                messages = listOf(
                    ChatTurn("system", systemPrompt),
                    ChatTurn("user", userPrompt)
                ),
                temperature = temperature,
                maxTokens = maxTokens,
                taskCategory = taskCategory
            )
        )
    }
}
