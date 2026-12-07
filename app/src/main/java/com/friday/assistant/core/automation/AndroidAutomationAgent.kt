package com.friday.assistant.core.automation

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.core.security.SecurityApprovalManager
import com.friday.assistant.service.FridayAccessibilityService

/**
 * Coordinates Android Accessibility screen inspection, UI element text reading,
 * and user-approved screen gestures / navigation.
 */
class AndroidAutomationAgent(
    private val context: Context,
    private val security: SecurityApprovalManager
) {
    fun isAccessibilityEnabled(): Boolean = FridayAccessibilityService.instance != null

    fun openAccessibilitySettings() {
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun readCurrentScreenText(): Result<String> {
        val service = FridayAccessibilityService.instance
            ?: return Result.failure(IllegalStateException("FRIDAY Accessibility Service is not enabled."))
        return Result.success(service.captureVisibleScreenText())
    }

    suspend fun performGlobalAction(actionName: String): Result<String> {
        val service = FridayAccessibilityService.instance
            ?: return Result.failure(IllegalStateException("Enable FRIDAY Accessibility Service first."))
        val approved = security.requestApproval(
            title = "Approve Screen Automation",
            description = "Allow FRIDAY to perform accessibility navigation action: $actionName?",
            actionType = "ACCESSIBILITY_ACTION",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = actionName
        )
        if (!approved) return Result.failure(IllegalStateException("Action denied by user."))
        val ok = service.executeGlobalCommand(actionName)
        return if (ok) Result.success("Executed '$actionName' on current screen.")
        else Result.failure(IllegalStateException("Android Accessibility declined or unsupported action '$actionName'."))
    }

    suspend fun clickNodeByText(label: String): Result<String> {
        val service = FridayAccessibilityService.instance
            ?: return Result.failure(IllegalStateException("Enable FRIDAY Accessibility Service first."))
        val approved = security.requestApproval(
            title = "Approve Screen Tap",
            description = "Tap UI element containing '$label'?",
            actionType = "ACCESSIBILITY_CLICK",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = label
        )
        if (!approved) return Result.failure(IllegalStateException("Tap cancelled by user."))
        val clicked = service.clickFirstNodeMatching(label)
        return if (clicked) Result.success("Tapped '$label'.")
        else Result.failure(IllegalStateException("Could not find clickable node matching '$label'."))
    }
}
