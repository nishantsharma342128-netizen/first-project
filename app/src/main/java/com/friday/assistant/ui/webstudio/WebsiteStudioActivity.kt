package com.friday.assistant.ui.webstudio

import android.os.Bundle
import android.content.Intent
import androidx.core.content.ContextCompat
import com.friday.assistant.service.BackgroundBuildService
import android.widget.ArrayAdapter
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.webstudio.WebsiteStudioEngine
import com.friday.assistant.data.local.entity.ProjectEntity
import com.friday.assistant.databinding.ActivityWebsiteStudioBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch
import java.io.File

class WebsiteStudioActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityWebsiteStudioBinding
    private var lastProject: ProjectEntity? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWebsiteStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.sitePreviewWebView.settings.javaScriptEnabled = true
        val templates = WebsiteStudioEngine.SiteTemplate.values()
        binding.siteTemplateSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            templates.map { it.label }
        )

        binding.btnCreateWebsite.setOnClickListener {
            val name = binding.siteNameEdit.text.toString().trim().ifBlank { "FridayPortal" }
            val desc = binding.siteDescEdit.text.toString().trim().ifBlank { "Next-generation AI companion and automation suite." }
            val seo = binding.siteSeoEdit.text.toString().trim().ifBlank { "AI assistant, Android automation, FRIDAY OS" }
            val template = templates[binding.siteTemplateSpinner.selectedItemPosition]

            val task = Intent(this, BackgroundBuildService::class.java)
                .setAction(BackgroundBuildService.ACTION_WEBSITE)
                .putExtra(BackgroundBuildService.EXTRA_NAME, name)
                .putExtra(BackgroundBuildService.EXTRA_DESC, desc)
                .putExtra(BackgroundBuildService.EXTRA_SEO, seo)
                .putExtra(BackgroundBuildService.EXTRA_TEMPLATE, templates.indexOf(template))
            ContextCompat.startForegroundService(this, task)
            binding.siteStatusText.text = "KAREN is generating the website in the background. You can leave this screen; a notification will appear when it is ready."
        }

        binding.btnPublishGitHub.setOnClickListener {
            val proj = lastProject
            val repo = binding.githubRepoEdit.text.toString().trim()
            if (proj == null || repo.isEmpty()) {
                binding.siteStatusText.text = "Generate a website and specify 'owner/repo' first."
                return@setOnClickListener
            }
            lifecycleScope.launch {
                val res = locator.websiteStudio.publishToGitHub(proj, repo)
                binding.siteStatusText.text = res.fold({ it }, { "Publish error: ${it.message}" })
            }
        }
    }
}
