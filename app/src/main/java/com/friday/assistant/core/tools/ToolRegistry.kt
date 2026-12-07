package com.friday.assistant.core.tools

import java.util.concurrent.ConcurrentHashMap

class ToolRegistry {
    private val tools = ConcurrentHashMap<String, FridayTool>()

    fun register(tool: FridayTool) {
        tools[tool.metadata.id] = tool
    }

    fun get(id: String): FridayTool? = tools[id]

    fun listAll(): List<ToolMetadata> = tools.values.map { it.metadata }.sortedBy { it.category + it.name }

    fun describeForPlanner(): String {
        return listAll().joinToString("\n") { t ->
            "- ${t.id} [${t.category}, risk=${t.riskLevel}]: ${t.description}"
        }
    }
}
