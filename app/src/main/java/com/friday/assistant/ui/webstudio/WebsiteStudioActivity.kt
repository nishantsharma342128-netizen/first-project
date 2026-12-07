package com.friday.assistant.ui.webstudio

import android.os.Bundle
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

            binding.siteStatusText.text = "Generating website with SEO manifest..."
            lifecycleScope.launch {
                val res = locator.websiteStudio.createWebsite(name, desc, seo, template)
                res.fold(
                    onSuccess = { proj ->
                        lastProject = proj
                        val indexFile = File(proj.rootPath, "index.html")
                        binding.sitePreviewWebView.loadUrl("file://${indexFile.absolutePath}")
                        binding.siteStatusText.text = "Live preview loaded from ${indexFile.absolutePath}"
                    },
                    onFailure = {
                        binding.siteStatusText.text = "Website generation error: ${it.message}"
                    }
                )
            }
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
