package com.friday.assistant.ui.common

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import com.friday.assistant.ServiceLocator
import com.friday.assistant.core.security.ApprovalRequest
import com.friday.assistant.core.security.SecurityApprovalManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Base Activity wiring ServiceLocator and enforcing live human-in-the-loop approval dialogs
 * whenever FRIDAY attempts a sensitive or irreversible action.
 */
abstract class BaseFridayActivity : AppCompatActivity(), SecurityApprovalManager.ApprovalPromptListener {

    protected val locator: ServiceLocator
        get() = FridayApplication.instance.locator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        locator.security.registerUiListener(this)
    }

    override fun onPause() {
        locator.security.registerUiListener(null)
        super.onPause()
    }

    override suspend fun onRequestApproval(request: ApprovalRequest): Boolean = withContext(Dispatchers.Main) {
        if (isFinishing || isDestroyed) return@withContext false
        suspendCancellableCoroutine { cont ->
            MaterialAlertDialogBuilder(this@BaseFridayActivity)
                .setTitle("${getString(R.string.approval_required_title)} [${request.riskLevel}]")
                .setMessage("${request.title}\n\n${request.description}\n\nTarget: ${request.targetSummary}")
                .setCancelable(false)
                .setPositiveButton(R.string.btn_approve) { _, _ ->
                    if (cont.isActive) cont.resume(true)
                }
                .setNegativeButton(R.string.btn_deny) { _, _ ->
                    if (cont.isActive) cont.resume(false)
                }
                .show()
        }
    }
}
