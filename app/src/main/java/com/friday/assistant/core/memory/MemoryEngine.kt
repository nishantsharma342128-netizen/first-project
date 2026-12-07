package com.friday.assistant.core.memory

import com.friday.assistant.data.local.dao.MemoryDao
import com.friday.assistant.data.local.entity.MemoryEntity
import kotlinx.coroutines.flow.Flow

/**
 * Long-term personal memory and learning engine backed by Room.
 * Extracts durable user preferences/facts and retrieves relevant context for prompts.
 */
class MemoryEngine(private val memoryDao: MemoryDao) {

    fun observeMemories(): Flow<List<MemoryEntity>> = memoryDao.observeAll()

    suspend fun remember(
        category: String,
        key: String,
        content: String,
        importance: Int = 3,
        source: String = "USER"
    ): Long {
        val cleanContent = content.trim()
        if (cleanContent.isEmpty()) return -1L
        val existing = memoryDao.search(key).firstOrNull { it.key.equals(key, ignoreCase = true) }
        val entity = if (existing != null) {
            existing.copy(
                category = category,
                content = cleanContent,
                importance = importance.coerceIn(1, 5),
                updatedAt = System.currentTimeMillis()
            )
        } else {
            MemoryEntity(
                category = category,
                key = key.trim(),
                content = cleanContent,
                importance = importance.coerceIn(1, 5),
                source = source
            )
        }
        return memoryDao.upsert(entity)
    }

    suspend fun forget(memory: MemoryEntity) {
        memoryDao.delete(memory)
    }

    suspend fun recallRelevant(query: String, maxItems: Int = 8): List<MemoryEntity> {
        val all = memoryDao.getAll()
        if (all.isEmpty()) return emptyList()
        val tokens = query.lowercase()
            .split(Regex("[^a-z0-9\\u0900-\\u097F]+"))
            .filter { it.length >= 3 }
            .toSet()

        if (tokens.isEmpty()) {
            return all.take(maxItems)
        }

        return all.map { memory ->
            val haystack = "${memory.key} ${memory.category} ${memory.content}".lowercase()
            val overlap = tokens.count { haystack.contains(it) }
            val score = (overlap * 3.0) + memory.importance.toDouble()
            memory to score
        }
            .sortedByDescending { it.second }
            .take(maxItems)
            .map { it.first }
    }

    suspend fun buildMemoryContextBlock(query: String): String {
        val items = recallRelevant(query, maxItems = 6)
        if (items.isEmpty()) return ""
        return buildString {
            appendLine("[LONG-TERM MEMORY CONTEXT]")
            items.forEach { m ->
                appendLine("- (${m.category}) ${m.key}: ${m.content}")
            }
        }
    }

    suspend fun learnFromConversationTurn(userMessage: String) {
        val lower = userMessage.lowercase()
        val patterns = listOf(
            Regex("""(?i)my name is ([a-zA-Z0-9_ ]{2,40})""") to ("FACT" to "user_name"),
            Regex("""(?i)mera naam ([a-zA-Z0-9_ ]{2,40}) hai""") to ("FACT" to "user_name"),
            Regex("""(?i)remember that (.{6,160})""") to ("FACT" to "user_note_${System.currentTimeMillis() % 10000}"),
            Regex("""(?i)yaad rakhna (.{6,160})""") to ("FACT" to "user_note_${System.currentTimeMillis() % 10000}"),
            Regex("""(?i)i prefer (.{4,120})""") to ("PREFERENCE" to "preference_${System.currentTimeMillis() % 10000}")
        )
        for ((regex, meta) in patterns) {
            val match = regex.find(userMessage)
            if (match != null) {
                val value = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (value.isNotBlank()) {
                    remember(meta.first, meta.second, value, importance = 4, source = "AUTO_LEARNED")
                }
            }
        }
        if (lower.contains("autocut ai")) {
            remember("PROJECT", "owned_app_autocut", "User owns and manages the Android app 'AutoCut AI'.", importance = 5, source = "AUTO_LEARNED")
        }
    }
}
