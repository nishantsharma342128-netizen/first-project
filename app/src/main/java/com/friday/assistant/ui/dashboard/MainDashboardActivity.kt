package com.friday.assistant.ui.dashboard

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.databinding.ActivityMainDashboardBinding
import com.friday.assistant.service.FloatingOrbService
import com.friday.assistant.ui.automation.AutomationDashboardActivity
import com.friday.assistant.ui.builder.AppBuilderActivity
import com.friday.assistant.ui.chat.ChatVoiceActivity
import com.friday.assistant.ui.coding.CodingStudioActivity
import com.friday.assistant.ui.common.AnimatedAiOrbView
import com.friday.assistant.ui.common.BaseFridayActivity
import com.friday.assistant.ui.creator.CreatorStudioActivity
import com.friday.assistant.ui.history.TaskHistoryActivity
import com.friday.assistant.ui.media.MediaLibraryActivity\nimport com.friday.assistant.ui.memory.MemoryManagerActivity
import com.friday.assistant.ui.models.ModelManagerActivity
import com.friday.assistant.ui.permissions.PermissionsManagerActivity
import com.friday.assistant.ui.personas.PersonasActivity
import com.friday.assistant.ui.projects.ProjectsManagerActivity
import com.friday.assistant.ui.settings.SettingsApiActivity
import com.friday.assistant.ui.tools.ToolsDashboardActivity
import com.friday.assistant.ui.webstudio.WebsiteStudioActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainDashboardActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityMainDashboardBinding
    private var orbRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        observeState()
        bindNavigation()
    }

    private fun observeState() {
        lifecycleScope.launch {
            locator.preferences.settingsFlow.collectLatest { s ->
                binding.activePersonaStatusText.text =
                    "KAREN • Route: ${s.primaryProvider} • Lang: ${s.languageMode}"
            }
        }

        lifecycleScope.launch {
            locator.multiStepExecutor.snapshot.collectLatest { snap ->
                binding.liveTaskTitleText.text = "KAREN • ${snap.title} [${snap.status}]"
                binding.liveTaskStepText.text = if (snap.totalSteps > 0) {
                    "Step ${snap.currentStep}/${snap.totalSteps}: ${snap.currentStepLabel}"
                } else {
                    "Ready. Approval mode active for sensitive & irreversible tasks."
                }
                binding.dashboardOrbView.setMode(
                    when (snap.status) {
                        "RUNNING" -> AnimatedAiOrbView.OrbMode.EXECUTING
                        "PAUSED" -> AnimatedAiOrbView.OrbMode.THINKING
                        else -> AnimatedAiOrbView.OrbMode.IDLE
                    }
                )
            }
        }
    }

    private fun bindNavigation() {
        binding.btnOpenChat.setOnClickListener {
            startActivity(Intent(this, ChatVoiceActivity::class.java))
        }
        binding.btnVoiceInstant.setOnClickListener {
            startActivity(
                Intent(this, ChatVoiceActivity::class.java)
                    .putExtra(ChatVoiceActivity.EXTRA_START_LISTENING, true)
            )
        }
        binding.btnPauseTask.setOnClickListener {
            val snap = locator.multiStepExecutor.snapshot.value
            if (snap.isPaused) locator.multiStepExecutor.resume() else locator.multiStepExecutor.pause()
        }
        binding.btnCancelTask.setOnClickListener {
            locator.multiStepExecutor.cancel()
        }
        binding.btnToggleOrb.setOnClickListener { toggleFloatingOrb() }

        binding.navMediaLibrary.setOnClickListener { startActivity(Intent(this, MediaLibraryActivity::class.java)) }\n        binding.navAppBuilder.setOnClickListener { startActivity(Intent(this, AppBuilderActivity::class.java)) }
        binding.navCodingStudio.setOnClickListener { startActivity(Intent(this, CodingStudioActivity::class.java)) }
        binding.navWebsiteStudio.setOnClickListener { startActivity(Intent(this, WebsiteStudioActivity::class.java)) }
        binding.navCreatorStudio.setOnClickListener { startActivity(Intent(this, CreatorStudioActivity::class.java)) }
        binding.navToolsDashboard.setOnClickListener { startActivity(Intent(this, ToolsDashboardActivity::class.java)) }
        binding.navPersonas.setOnClickListener { startActivity(Intent(this, PersonasActivity::class.java)) }
        binding.navProjects.setOnClickListener { startActivity(Intent(this, ProjectsManagerActivity::class.java)) }
        binding.navAutomation.setOnClickListener { startActivity(Intent(this, AutomationDashboardActivity::class.java)) }
        binding.navMemory.setOnClickListener { startActivity(Intent(this, MemoryManagerActivity::class.java)) }
        binding.navTaskHistory.setOnClickListener { startActivity(Intent(this, TaskHistoryActivity::class.java)) }
        binding.navModels.setOnClickListener { startActivity(Intent(this, ModelManagerActivity::class.java)) }
        binding.navPermissions.setOnClickListener { startActivity(Intent(this, PermissionsManagerActivity::class.java)) }
        binding.navSettingsApi.setOnClickListener { startActivity(Intent(this, SettingsApiActivity::class.java)) }
    }

    private fun toggleFloatingOrb() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant 'Display over other apps' permission for Floating Orb.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, FloatingOrbService::class.java)
        if (!orbRunning) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            orbRunning = true
            binding.btnToggleOrb.text = "ORB: ON"
        } else {
            stopService(intent)
            orbRunning = false
            binding.btnToggleOrb.text = "FLOAT ORB"
        }
    }
}
