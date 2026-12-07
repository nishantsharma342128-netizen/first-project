package com.friday.assistant.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * AccessibilityService providing screen reading, visible UI text extraction,
 * and user-approved navigation/click automation.
 */
class FridayAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Event stream monitored on demand when user asks FRIDAY to read or automate screen
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun captureVisibleScreenText(): String {
        val root = rootInActiveWindow ?: return "No active window content accessible."
        val out = StringBuilder()
        collectText(root, out, 0)
        return out.toString().trim().ifBlank { "No readable text found on current screen." }
    }

    fun executeGlobalCommand(actionName: String): Boolean {
        val code = when (actionName.uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun clickFirstNodeMatching(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val nodeText = "${node.text ?: ""} ${node.contentDescription ?: ""}"
            if (nodeText.contains(label, ignoreCase = true)) {
                var target: AccessibilityNodeInfo? = node
                while (target != null) {
                    if (target.isClickable) {
                        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    target = target.parent
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 24) return
        val txt = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        if (!txt.isNullOrEmpty()) sb.appendLine(txt)
        else if (!desc.isNullOrEmpty()) sb.appendLine("[$desc]")
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), sb, depth + 1)
        }
    }

    companion object {
        @Volatile
        var instance: FridayAccessibilityService? = null
            private set
    }
}
