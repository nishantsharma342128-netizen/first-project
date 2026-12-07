package com.friday.assistant

import com.friday.assistant.core.agent.AgentIntent
import com.friday.assistant.core.agent.ErrorRecovery
import com.friday.assistant.core.agent.IntentRecognizer
import com.friday.assistant.core.ai.PersonaRegistry
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.core.tools.FridayTool
import com.friday.assistant.core.tools.ToolExecutionResult
import com.friday.assistant.core.tools.ToolMetadata
import com.friday.assistant.core.tools.ToolRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FridayCoreUnitTest {

    @Test
    fun intentRecognizer_classifiesCoreWorkflows() {
        val recognizer = IntentRecognizer()
        assertEquals(AgentIntent.AUTONOMOUS_APP_BUILD, recognizer.classify("FRIDAY, create an Android application for expense tracking"))
        assertEquals(AgentIntent.APP_REVIEW_IMPROVEMENT, recognizer.classify("FRIDAY, analyse my AutoCut AI reviews"))
        assertEquals(AgentIntent.WEBSITE_CREATION, recognizer.classify("Build a dark neon portfolio website"))
        assertEquals(AgentIntent.VIDEO_CREATION, recognizer.classify("Edit my video reel with subtitles"))
        assertEquals(AgentIntent.TOOL_ACTION, recognizer.classify("Turn on flashlight and check weather"))
        assertEquals(AgentIntent.CONVERSATION, recognizer.classify("Kya haal hai aaj?"))
    }

    @Test
    fun personaRegistry_containsAllFourPersonas() {
        val ids = PersonaRegistry.personas.map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf("FRIDAY", "JARVIS", "EDITH", "ISHA")))
        assertEquals("FRIDAY", PersonaRegistry.getById("UNKNOWN_ID").id)
        PersonaRegistry.personas.forEach { persona ->
            assertTrue(persona.systemPrompt.isNotBlank())
            assertTrue(persona.greeting.isNotBlank())
        }
    }

    @Test
    fun errorRecovery_retriesTransientFailures() = runTest {
        val recovery = ErrorRecovery()
        var count = 0
        val res = recovery.withRetry(attempts = 3, initialDelayMs = 1L) {
            count++
            if (count < 3) throw IllegalStateException("Transient timeout")
            "OK"
        }
        assertTrue(res.isSuccess)
        assertEquals("OK", res.getOrNull())
        assertEquals(3, count)
    }

    @Test
    fun toolRegistry_registersAndDescribesTools() = runTest {
        val registry = ToolRegistry()
        val dummyTool = object : FridayTool {
            override val metadata = ToolMetadata("ping_tool", "Ping", "DIAGNOSTICS", "Checks ping", RiskLevel.SAFE)
            override suspend fun execute(args: Map<String, String>) = ToolExecutionResult("ping_tool", true, true, "pong")
        }
        registry.register(dummyTool)
        assertNotNull(registry.get("ping_tool"))
        assertTrue(registry.describeForPlanner().contains("ping_tool"))
        assertEquals("pong", registry.get("ping_tool")!!.execute(emptyMap()).output)
    }
}
