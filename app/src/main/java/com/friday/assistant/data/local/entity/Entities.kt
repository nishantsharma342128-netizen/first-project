package com.friday.assistant.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val personaId: String,
    val languageHint: String = "AUTO",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String, // "user", "assistant", "system", "tool"
    val content: String,
    val personaId: String,
    val modelUsed: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "PREFERENCE", "FACT", "PROJECT", "CONTACT", "WORKFLOW"
    val key: String,
    val content: String,
    val importance: Int = 3, // 1..5
    val source: String = "USER",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val goal: String,
    val status: String, // "PLANNED", "RUNNING", "WAITING_APPROVAL", "PAUSED", "COMPLETED", "FAILED", "CANCELLED"
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val planJson: String = "[]",
    val checkpointJson: String = "{}",
    val verifiedSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_logs")
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val stepName: String,
    val level: String, // "INFO", "SUCCESS", "WARN", "ERROR", "APPROVAL"
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String, // "ANDROID_APP", "WEBSITE", "VIDEO_STUDIO"
    val rootPath: String,
    val packageName: String = "",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val description: String = "",
    val githubRepo: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val triggerType: String, // "INTERVAL", "DAILY_TIME", "VOICE_MACRO", "TELEGRAM", "BOOT"
    val intervalMinutes: Long = 60,
    val actionPrompt: String,
    val requiresApproval: Boolean = true,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastStatus: String = "NEVER_RUN"
)
