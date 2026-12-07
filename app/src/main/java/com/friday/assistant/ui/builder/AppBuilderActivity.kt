package com.friday.assistant.ui.builder

import android.os.Bundle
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

            binding.builderResultText.text = "Running autonomous build pipeline for $name..."
            lifecycleScope.launch {
                val report = locator.codingAgent.createAndroidAppProject(name, pkg, spec, template)
                binding.builderResultText.text = buildString {
                    appendLine(report.summary)
                    appendLine("Project Root: ${report.project.rootPath}")
                    appendLine("Standard ZIP: ${report.zipFile?.absolutePath ?: "N/A"}")
                    appendLine("CodeAssist ZIP: ${report.codeAssistZipFile?.absolutePath ?: "N/A"}")
                    appendLine("\nFiles Created (${report.filesCreated.size}):")
                    report.filesCreated.forEach { appendLine("• $it") }
                    if (report.validationIssues.isNotEmpty()) {
                        appendLine("\nValidation Diagnostics:")
                        report.validationIssues.forEach { appendLine("[${it.severity}] ${it.file}: ${it.message}") }
                    }
                }
            }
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
