package com.friday.assistant

import android.content.Context
import com.friday.assistant.core.agent.ErrorRecovery
import com.friday.assistant.core.agent.IntentRecognizer
import com.friday.assistant.core.agent.MultiStepExecutor
import com.friday.assistant.core.agent.TaskPlanner
import com.friday.assistant.core.ai.AiBrain
import com.friday.assistant.core.ai.ModelRouter
import com.friday.assistant.core.automation.AndroidAutomationAgent
import com.friday.assistant.core.browser.BrowserAgent
import com.friday.assistant.core.coding.EdithCodingAgent
import com.friday.assistant.core.creator.CreatorStudioEngine
import com.friday.assistant.core.files.FileOperations
import com.friday.assistant.core.memory.MemoryEngine
import com.friday.assistant.core.security.SecureVault
import com.friday.assistant.core.security.SecurityApprovalManager
import com.friday.assistant.core.tools.FridayToolFactory
import com.friday.assistant.core.tools.ToolRegistry
import com.friday.assistant.core.vision.VisionEngine
import com.friday.assistant.core.voice.VoiceEngine
import com.friday.assistant.core.webstudio.WebsiteStudioEngine
import com.friday.assistant.data.local.FridayDatabase
import com.friday.assistant.data.preferences.FridayPreferences

class ServiceLocator(context: Context) {
    private val appContext = context.applicationContext

    val database: FridayDatabase by lazy { FridayDatabase.getInstance(appContext) }
    val preferences: FridayPreferences by lazy { FridayPreferences(appContext) }
    val vault: SecureVault by lazy { SecureVault(appContext) }
    val security: SecurityApprovalManager by lazy { SecurityApprovalManager(appContext) }
    val fileOps: FileOperations by lazy { FileOperations(security) }

    val memoryEngine: MemoryEngine by lazy { MemoryEngine(database.memoryDao()) }
    val modelRouter: ModelRouter by lazy { ModelRouter(vault, preferences) }
    val aiBrain: AiBrain by lazy { AiBrain(modelRouter, memoryEngine, database.conversationDao(), preferences) }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry().also { reg ->
            FridayToolFactory.registerAll(reg, appContext, vault, preferences, security, fileOps)
        }
    }

    val voiceEngine: VoiceEngine by lazy { VoiceEngine(appContext, preferences) }
    val visionEngine: VisionEngine by lazy { VisionEngine(appContext, modelRouter) }
    val browserAgent: BrowserAgent by lazy { BrowserAgent(aiBrain) }
    val automationAgent: AndroidAutomationAgent by lazy { AndroidAutomationAgent(appContext, security) }

    val intentRecognizer: IntentRecognizer by lazy { IntentRecognizer() }
    val taskPlanner: TaskPlanner by lazy { TaskPlanner(aiBrain, toolRegistry) }
    val errorRecovery: ErrorRecovery by lazy { ErrorRecovery() }
    val multiStepExecutor: MultiStepExecutor by lazy {
        MultiStepExecutor(database.taskDao(), aiBrain, toolRegistry, security, fileOps, errorRecovery)
    }

    val codingAgent: EdithCodingAgent by lazy {
        EdithCodingAgent(aiBrain, fileOps, database.projectDao(), security)
    }
    val websiteStudio: WebsiteStudioEngine by lazy {
        WebsiteStudioEngine(aiBrain, fileOps, database.projectDao(), toolRegistry)
    }
    val creatorStudio: CreatorStudioEngine by lazy {
        CreatorStudioEngine(appContext, aiBrain, security)
    }
}
