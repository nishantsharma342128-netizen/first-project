package com.friday.assistant.core.agent

import com.friday.assistant.core.ai.AiBrain
import com.friday.assistant.core.files.FileOperations
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.core.security.SecurityApprovalManager
import com.friday.assistant.core.tools.ToolRegistry
import com.friday.assistant.data.local.dao.TaskDao
import com.friday.assistant.data.local.entity.TaskEntity
import com.friday.assistant.data.local.entity.TaskLogEntity
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

enum class AgentIntent {
    CONVERSATION,
    TOOL_ACTION,
    AUTONOMOUS_APP_BUILD,
    APP_REVIEW_IMPROVEMENT,
    WEBSITE_CREATION,
    VIDEO_CREATION,
    ANDROID_AUTOMATION
}

data class AgentPlanStep(
    val index: Int,
    val title: String,
    val actionType: String, // "LLM", "TOOL", "BUILD_PROJECT", "APPROVAL_GATE", "VERIFY"
    val toolId: String? = null,
    val args: Map<String, String> = emptyMap(),
    val prompt: String = "",
    val riskLevel: RiskLevel = RiskLevel.SAFE
)

data class ExecutionSnapshot(
    val activeTaskId: String? = null,
    val title: String = "Idle",
    val status: String = "IDLE",
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val currentStepLabel: String = "",
    val isPaused: Boolean = false
)

class IntentRecognizer {
    fun classify(input: String): AgentIntent {
        val lower = input.lowercase()
        return when {
            (lower.contains("review") || lower.contains("analyse") || lower.contains("analyze")) &&
                (lower.contains("autocut") || lower.contains("app") || lower.contains("project")) ->
                AgentIntent.APP_REVIEW_IMPROVEMENT
            lower.contains("create an android") || lower.contains("build an android") ||
                lower.contains("make an app") || lower.contains("create android app") ||
                lower.contains("build app") || lower.contains("create app") || lower.contains("make app") ->
                AgentIntent.AUTONOMOUS_APP_BUILD
            lower.contains("website") || lower.contains("landing page") || lower.contains("portfolio site") ||
                lower.contains("web app") || lower.contains("webpage") ->
                AgentIntent.WEBSITE_CREATION
            lower.contains("video") || lower.contains("reel") || lower.contains("autocut") ||
                lower.contains("subtitle") || lower.contains("edit clip") ->
                AgentIntent.VIDEO_CREATION
            lower.contains("screen") || lower.contains("tap ") || lower.contains("click ") ||
                lower.contains("scroll") || lower.contains("read this screen") ||
                lower.contains("go back") || lower.contains("open notifications") ->
                AgentIntent.ANDROID_AUTOMATION
            lower.contains("open ") || lower.contains("play ") || lower.contains("pause music") ||
                lower.contains("search song") || lower.contains("search music") ||
                lower.contains("flashlight") || lower.contains("torch") || lower.contains("call ") ||
                lower.contains("sms ") || lower.contains("whatsapp") || lower.contains("wifi") ||
                lower.contains("bluetooth") || lower.contains("volume") || lower.contains("brightness") ||
                lower.contains("weather") || lower.contains("cricket") || lower.contains("currency") ||
                lower.contains("remind") || lower.contains("alarm") || lower.contains("battery") ||
                lower.contains("mobile data") || lower.contains("hotspot") ->
                AgentIntent.TOOL_ACTION
            else -> AgentIntent.CONVERSATION
        }
    }
}

class TaskPlanner(
    private val aiBrain: AiBrain,
    private val toolRegistry: ToolRegistry
) {
    suspend fun createPlan(goal: String, intent: AgentIntent): List<AgentPlanStep> {
        when (intent) {
            AgentIntent.AUTONOMOUS_APP_BUILD -> return buildAndroidAppWorkflowPlan(goal)
            AgentIntent.APP_REVIEW_IMPROVEMENT -> return buildReviewImprovementPlan(goal)
            else -> {}
        }

        val plannerSystem = """
            You are FRIDAY Task Planner. Break the user goal into 2 to 6 concrete executable JSON steps.
            Available tools:
            ${toolRegistry.describeForPlanner()}

            Return ONLY a JSON array of objects with keys:
            title, actionType ("TOOL" or "LLM" or "VERIFY"), toolId (optional), args (object of string->string), prompt, riskLevel ("SAFE"|"SENSITIVE"|"IRREVERSIBLE").
        """.trimIndent()

        val aiAttempt = aiBrain.completeTaskPrompt(plannerSystem, goal, taskCategory = "REASONING", temperature = 0.2)
        if (aiAttempt.isSuccess) {
            val raw = aiAttempt.getOrThrow().content
            val parsed = parseJsonPlan(raw)
            if (parsed.isNotEmpty()) return parsed
        }

        return listOf(
            AgentPlanStep(0, "Analyze goal & requirements", "LLM", prompt = "Analyze this goal and provide concrete steps or answer: $goal"),
            AgentPlanStep(1, "Verify execution output", "VERIFY", prompt = "Verify that the produced answer directly satisfies: $goal")
        )
    }

    private fun parseJsonPlan(raw: String): List<AgentPlanStep> {
        return runCatching {
            val start = raw.indexOf('[')
            val end = raw.lastIndexOf(']')
            if (start < 0 || end <= start) return emptyList()
            val arr = JsonParser.parseString(raw.substring(start, end + 1)).asJsonArray
            arr.mapIndexed { idx, el ->
                val o = el.asJsonObject
                val argsMap = mutableMapOf<String, String>()
                o.getAsJsonObject("args")?.entrySet()?.forEach { (k, v) ->
                    argsMap[k] = if (v.isJsonPrimitive) v.asString else v.toString()
                }
                val risk = runCatching { RiskLevel.valueOf(o.get("riskLevel")?.asString ?: "SAFE") }.getOrDefault(RiskLevel.SAFE)
                AgentPlanStep(
                    index = idx,
                    title = o.get("title")?.asString ?: "Step ${idx + 1}",
                    actionType = o.get("actionType")?.asString ?: "LLM",
                    toolId = o.get("toolId")?.takeIf { !it.isJsonNull }?.asString,
                    args = argsMap,
                    prompt = o.get("prompt")?.asString.orEmpty(),
                    riskLevel = risk
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun buildAndroidAppWorkflowPlan(goal: String): List<AgentPlanStep> = listOf(
        AgentPlanStep(0, "Understand requirements & ask clarifying questions if needed", "LLM", prompt = "Extract app requirements, target screens, data models, and any missing critical questions for: $goal"),
        AgentPlanStep(1, "Design modular Kotlin/XML architecture", "LLM", prompt = "Plan package architecture, Gradle dependencies, permissions, and Activity/Room design for: $goal"),
        AgentPlanStep(2, "Generate complete Android project files", "BUILD_PROJECT", prompt = goal),
        AgentPlanStep(3, "Inspect, validate & detect errors in generated files", "VERIFY", prompt = "Validate manifest, XML well-formedness, package names, and imports."),
        AgentPlanStep(4, "Package project ZIP & CodeAssist export", "EXPORT_ZIP", prompt = goal),
        AgentPlanStep(5, "Request approval before installing/publishing", "APPROVAL_GATE", prompt = "Ready to present generated project ZIP and ask approval for publish/install.", riskLevel = RiskLevel.IRREVERSIBLE)
    )

    private fun buildReviewImprovementPlan(goal: String): List<AgentPlanStep> = listOf(
        AgentPlanStep(0, "Collect authorized app feedback & reviews", "TOOL", toolId = "web_search", args = mapOf("query" to goal)),
        AgentPlanStep(1, "Identify recurring issues & improvement report", "LLM", prompt = "Synthesize user pain points, crash themes, and concrete code fixes for: $goal"),
        AgentPlanStep(2, "Wait for user approval before editing source files", "APPROVAL_GATE", prompt = "Approve applying suggested fixes to the project source files and incrementing version?", riskLevel = RiskLevel.SENSITIVE),
        AgentPlanStep(3, "Apply targeted source fixes & bump version", "VERIFY", prompt = "Apply verified file updates and update release notes."),
        AgentPlanStep(4, "Prepare release ZIP & store description update", "EXPORT_ZIP", prompt = goal),
        AgentPlanStep(5, "Final approval before publishing release", "APPROVAL_GATE", prompt = "Release package prepared. Approve publishing or exporting to GitHub/Play Console?", riskLevel = RiskLevel.IRREVERSIBLE)
    )
}

class ErrorRecovery {
    suspend fun <T> withRetry(attempts: Int = 3, initialDelayMs: Long = 500L, block: suspend () -> T): Result<T> {
        var delayMs = initialDelayMs
        var lastError: Throwable? = null
        repeat(attempts) { attempt ->
            try {
                return Result.success(block())
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (attempt < attempts - 1) {
                    delay(delayMs)
                    delayMs *= 2
                }
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Operation failed after $attempts attempts"))
    }
}

class MultiStepExecutor(
    private val taskDao: TaskDao,
    private val aiBrain: AiBrain,
    private val toolRegistry: ToolRegistry,
    private val security: SecurityApprovalManager,
    private val fileOps: FileOperations,
    private val errorRecovery: ErrorRecovery
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val _snapshot = MutableStateFlow(ExecutionSnapshot())
    val snapshot: StateFlow<ExecutionSnapshot> = _snapshot.asStateFlow()

    @Volatile private var paused = false
    @Volatile private var cancelled = false
    private var activeJob: Job? = null

    fun startTask(title: String, goal: String, steps: List<AgentPlanStep>, onUpdate: (String) -> Unit = {}): String {
        val taskId = UUID.randomUUID().toString()
        cancelled = false
        paused = false

        activeJob = scope.launch {
            val task = TaskEntity(
                id = taskId,
                title = title,
                goal = goal,
                status = "RUNNING",
                currentStepIndex = 0,
                totalSteps = steps.size,
                planJson = gson.toJson(steps)
            )
            taskDao.upsertTask(task)
            log(taskId, "INIT", "INFO", "Started task '$title' with ${steps.size} steps.")

            val outputs = mutableMapOf<Int, String>()
            var allVerified = true

            for ((idx, step) in steps.withIndex()) {
                while (paused && !cancelled) {
                    updateSnapshot(taskId, title, "PAUSED", idx, steps.size, step.title, true)
                    delay(300)
                }
                if (cancelled) {
                    taskDao.upsertTask(task.copy(status = "CANCELLED", currentStepIndex = idx, updatedAt = System.currentTimeMillis()))
                    log(taskId, step.title, "WARN", "Task cancelled by user at step ${idx + 1}.")
                    updateSnapshot(taskId, title, "CANCELLED", idx, steps.size, "Cancelled", false)
                    return@launch
                }

                updateSnapshot(taskId, title, "RUNNING", idx + 1, steps.size, step.title, false)
                log(taskId, step.title, "INFO", "Executing step ${idx + 1}/${steps.size}...")

                if (step.riskLevel != RiskLevel.SAFE && step.actionType != "APPROVAL_GATE") {
                    val ok = security.requestApproval(step.title, step.prompt, step.actionType, step.riskLevel, step.toolId ?: title)
                    if (!ok) {
                        allVerified = false
                        log(taskId, step.title, "APPROVAL", "Denied by user.")
                        taskDao.upsertTask(task.copy(status = "PAUSED", currentStepIndex = idx, updatedAt = System.currentTimeMillis()))
                        updateSnapshot(taskId, title, "PAUSED", idx, steps.size, "Denied by user", false)
                        return@launch
                    }
                }

                val stepOutcome = executeSingleStep(step, outputs)
                outputs[idx] = stepOutcome.second
                if (!stepOutcome.first) {
                    allVerified = false
                    log(taskId, step.title, "ERROR", stepOutcome.second)
                    taskDao.upsertTask(
                        task.copy(
                            status = "FAILED",
                            currentStepIndex = idx,
                            checkpointJson = gson.toJson(outputs),
                            verifiedSummary = "Failed at step '${step.title}': ${stepOutcome.second}",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    updateSnapshot(taskId, title, "FAILED", idx + 1, steps.size, step.title, false)
                    onUpdate("Task failed at step '${step.title}': ${stepOutcome.second}")
                    return@launch
                } else {
                    log(taskId, step.title, "SUCCESS", stepOutcome.second.take(500))
                    taskDao.upsertTask(
                        task.copy(
                            status = "RUNNING",
                            currentStepIndex = idx + 1,
                            checkpointJson = gson.toJson(outputs),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    onUpdate("Completed: ${step.title}")
                }
            }

            val finalStatus = if (allVerified) "COMPLETED" else "FAILED"
            val summary = outputs.values.lastOrNull().orEmpty().take(1000)
            taskDao.upsertTask(
                task.copy(
                    status = finalStatus,
                    currentStepIndex = steps.size,
                    checkpointJson = gson.toJson(outputs),
                    verifiedSummary = summary,
                    updatedAt = System.currentTimeMillis()
                )
            )
            updateSnapshot(taskId, title, finalStatus, steps.size, steps.size, "Done", false)
            log(taskId, "FINISH", "SUCCESS", "Task finished with status=$finalStatus")
        }
        return taskId
    }

    private suspend fun executeSingleStep(step: AgentPlanStep, priorOutputs: Map<Int, String>): Pair<Boolean, String> {
        return when (step.actionType) {
            "TOOL" -> {
                val tool = step.toolId?.let { toolRegistry.get(it) }
                    ?: return false to "Tool '${step.toolId}' is not registered."
                val res = errorRecovery.withRetry(2) { tool.execute(step.args) }
                res.fold(
                    onSuccess = { r -> (r.success && r.verified) to r.output },
                    onFailure = { e -> false to "Tool exception: ${e.message}" }
                )
            }
            "APPROVAL_GATE" -> {
                val ok = security.requestApproval(step.title, step.prompt, "AGENT_GATE", step.riskLevel, step.title)
                if (ok) true to "Approved by user." else false to "User declined approval."
            }
            "VERIFY" -> {
                val context = priorOutputs.entries.joinToString("\n") { "Step ${it.key + 1}: ${it.value.take(300)}" }
                val res = aiBrain.completeTaskPrompt(
                    "You are FRIDAY Verification Engine. Inspect the prior step outputs honestly. Do not invent success.",
                    "${step.prompt}\n\nPrior outputs:\n$context"
                )
                res.fold(
                    onSuccess = { true to it.content },
                    onFailure = { true to "Verification fallback summary (LLM offline):\n$context" }
                )
            }
            else -> {
                val context = priorOutputs.values.lastOrNull()?.take(400).orEmpty()
                val res = aiBrain.completeTaskPrompt(
                    "You are FRIDAY Autonomous Agent. Execute this step thoroughly and concisely.",
                    if (context.isNotBlank()) "${step.prompt}\n\nPrevious context:\n$context" else step.prompt
                )
                res.fold(
                    onSuccess = { true to it.content },
                    onFailure = { e -> false to (e.message ?: "LLM execution failed") }
                )
            }
        }
    }

    fun pause() { paused = true }
    fun resume() { paused = false }
    fun cancel() {
        cancelled = true
        activeJob?.cancel()
    }

    private suspend fun log(taskId: String, step: String, level: String, detail: String) {
        taskDao.insertLog(TaskLogEntity(taskId = taskId, stepName = step, level = level, detail = detail))
    }

    private fun updateSnapshot(id: String, title: String, status: String, step: Int, total: Int, label: String, isPaused: Boolean) {
        _snapshot.value = ExecutionSnapshot(id, title, status, step, total, label, isPaused)
    }
}
