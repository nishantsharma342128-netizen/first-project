package com.friday.assistant.ui.permissions

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.friday.assistant.databinding.ActivityPermissionsManagerBinding
import com.friday.assistant.ui.common.BaseFridayActivity

class PermissionsManagerActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityPermissionsManagerBinding

    private val multiPermLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshPermissionStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPermissionsManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnRequestRuntimePerms.setOnClickListener {
            val perms = mutableListOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CAMERA,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.SEND_SMS
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                perms.add(Manifest.permission.READ_MEDIA_VIDEO)
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            multiPermLauncher.launch(perms.toTypedArray())
        }

        binding.btnGrantOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        binding.btnOpenAccessibility.setOnClickListener {
            locator.automationAgent.openAccessibilitySettings()
        }

        binding.btnGrantWriteSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
    }

    private fun refreshPermissionStatus() {
        fun check(perm: String): String =
            if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) "GRANTED" else "NOT GRANTED"

        binding.permissionSummaryText.text = buildString {
            appendLine("Microphone (Voice): ${check(Manifest.permission.RECORD_AUDIO)}")
            appendLine("Camera (Vision & Torch): ${check(Manifest.permission.CAMERA)}")
            appendLine("Contacts: ${check(Manifest.permission.READ_CONTACTS)}")
            appendLine("Phone Calls: ${check(Manifest.permission.CALL_PHONE)}")
            appendLine("SMS: ${check(Manifest.permission.SEND_SMS)}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appendLine("Notifications: ${check(Manifest.permission.POST_NOTIFICATIONS)}")
            }
            appendLine("Floating Orb Overlay: ${if (Settings.canDrawOverlays(this@PermissionsManagerActivity)) "GRANTED" else "NOT GRANTED"}")
            appendLine("Write Settings (Brightness): ${if (Settings.System.canWrite(this@PermissionsManagerActivity)) "GRANTED" else "NOT GRANTED"}")
            append("Accessibility Screen Agent: ${if (locator.automationAgent.isAccessibilityEnabled()) "ACTIVE" else "DISABLED"}")
        }
    }
}
