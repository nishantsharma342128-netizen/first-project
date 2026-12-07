package com.friday.assistant.core.security

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

enum class RiskLevel {
    SAFE,
    SENSITIVE,
    IRREVERSIBLE
}

data class ApprovalRequest(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String,
    val actionType: String,
    val riskLevel: RiskLevel,
    val targetSummary: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Coordinates approval-based autonomy and filesystem sandboxing.
 * Sensitive or irreversible operations pause execution and await explicit user consent.
 */
class SecurityApprovalManager(private val context: Context) {

    interface ApprovalPromptListener {
        suspend fun onRequestApproval(request: ApprovalRequest): Boolean
    }

    private val _pendingRequest = MutableStateFlow<ApprovalRequest?>(null)
    val pendingRequest: StateFlow<ApprovalRequest?> = _pendingRequest.asStateFlow()

    private var pendingDeferred: CompletableDeferred<Boolean>? = null
    private var uiListener: ApprovalPromptListener? = null

    private val authorizedRoots: List<File> by lazy {
        listOfNotNull(
            File(context.filesDir, "projects"),
            File(context.filesDir, "exports"),
            File(context.filesDir, "media"),
            context.getExternalFilesDir(null)
        ).onEach { it.mkdirs() }
    }

    fun registerUiListener(listener: ApprovalPromptListener?) {
        uiListener = listener
    }

    fun isPathAuthorized(file: File): Boolean {
        val canonical = runCatching { file.canonicalFile }.getOrElse { return false }
        return authorizedRoots.any { root ->
            val rootCanonical = runCatching { root.canonicalFile }.getOrNull() ?: return@any false
            canonical.path == rootCanonical.path || canonical.path.startsWith(rootCanonical.path + File.separator)
        }
    }

    fun projectsRoot(): File = File(context.filesDir, "projects").apply { mkdirs() }
    fun exportsRoot(): File = File(context.filesDir, "exports").apply { mkdirs() }
    fun mediaRoot(): File = File(context.filesDir, "media").apply { mkdirs() }

    suspend fun requestApproval(
        title: String,
        description: String,
        actionType: String,
        riskLevel: RiskLevel,
        targetSummary: String
    ): Boolean {
        if (riskLevel == RiskLevel.SAFE) return true

        val request = ApprovalRequest(
            title = title,
            description = description,
            actionType = actionType,
            riskLevel = riskLevel,
            targetSummary = targetSummary
        )

        uiListener?.let { listener ->
            return listener.onRequestApproval(request)
        }

        val deferred = CompletableDeferred<Boolean>()
        pendingDeferred = deferred
        _pendingRequest.value = request
        return try {
            deferred.await()
        } finally {
            _pendingRequest.value = null
            pendingDeferred = null
        }
    }

    fun resolvePendingApproval(approved: Boolean) {
        pendingDeferred?.complete(approved)
    }
}
