package com.friday.assistant.ui.builder

import android.os.Bundle
import android.content.Intent
import androidx.core.content.ContextCompat
import com.friday.assistant.service.BackgroundBuildService
import android.widget.ArrayAdapter
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.coding.EdithCodingAgent
import com.friday.assistant.databinding.ActivityAppBuilderBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch

class AppBuilderActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityAppBuilderBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppBuilderBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val templates = EdithCodingAgent.AppTemplate.values()
        binding.appTemplateSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            templates.map { "${it.label} — ${it.description}" }
        )

        binding.btnBuildAppAutonomous.setOnClickListener {
            val name = binding.appNameEdit.text.toString().trim().ifBlank { "FridaySampleApp" }
            val pkg = binding.packageNameEdit.text.toString().trim().ifBlank { "com.friday.sampleapp" }
            val spec = binding.appSpecEdit.text.toString().trim().ifBlank { "Clean Android utility app with dashboard and local persistence." }
            val template = templates[binding.appTemplateSpinner.selectedItemPosition]

            val task = Intent(this, BackgroundBuildService::class.java)
                .setAction(BackgroundBuildService.ACTION_APP)
                .putExtra(BackgroundBuildService.EXTRA_NAME, name)
                .putExtra(BackgroundBuildService.EXTRA_PACKAGE, pkg)
                .putExtra(BackgroundBuildService.EXTRA_SPEC, spec)
                .putExtra(BackgroundBuildService.EXTRA_TEMPLATE, templates.indexOf(template))
            ContextCompat.startForegroundService(this, task)
            binding.builderResultText.text = "KAREN is building $name in the background. You can leave this screen; progress and completion will appear in notifications."
        }

        binding.btnAnalyzeReviewsUpgrade.setOnClickListener {
            val appName = binding.managedAppNameEdit.text.toString().trim().ifBlank { "AutoCut AI" }
            val reviews = binding.appReviewsInputEdit.text.toString().trim().ifBlank {
                "1) Export sometimes freezes on 4K clips. 2) Users want Hindi subtitle presets and faster jump-cut sensitivity slider."
            }
            binding.builderResultText.text = "Analyzing reviews for $appName..."
            lifecycleScope.launch {
                val res = locator.codingAgent.runReviewImprovementWorkflow(appName, reviews)
                binding.builderResultText.text = res.fold({ it }, { "Workflow failed: ${it.message}" })
            }
        }
    }
}
