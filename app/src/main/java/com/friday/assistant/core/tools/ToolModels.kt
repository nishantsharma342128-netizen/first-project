package com.friday.assistant.core.tools

import com.friday.assistant.core.security.RiskLevel

data class ToolMetadata(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val riskLevel: RiskLevel,
    val requiresPermission: String? = null,
    val requiredApiKey: String? = null
)

data class ToolExecutionResult(
    val toolId: String,
    val success: Boolean,
    val verified: Boolean,
    val output: String,
    val artifacts: Map<String, String> = emptyMap()
)

interface FridayTool {
    val metadata: ToolMetadata
    suspend fun execute(args: Map<String, String>): ToolExecutionResult
}
