package com.friday.assistant.ui.coding

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.data.local.entity.ProjectEntity
import com.friday.assistant.databinding.ActivityCodingStudioBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

class CodingStudioActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityCodingStudioBinding
    private var projects = listOf<ProjectEntity>()
    private var currentProject: ProjectEntity? = null
    private var currentFiles = listOf<String>()
    private var currentFilePath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCodingStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)

        lifecycleScope.launch {
            locator.database.projectDao().observeAll().collectLatest { list ->
                projects = list
                val names = if (list.isEmpty()) listOf("(No projects yet — create one in App Builder)") else list.map { "${it.name} (${it.type})" }
                binding.projectSpinner.adapter = ArrayAdapter(this@CodingStudioActivity, android.R.layout.simple_spinner_dropdown_item, names)
            }
        }

        binding.projectSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val proj = projects.getOrNull(position) ?: return
                currentProject = proj
                loadProjectFiles(proj)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.fileSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val proj = currentProject ?: return
                val rel = currentFiles.getOrNull(position) ?: return
                currentFilePath = rel
                val content = locator.fileOps.readProjectFile(File(proj.rootPath), rel).getOrDefault("")
                binding.codeEditorEdit.setText(content)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.btnGenerateCode.setOnClickListener {
            val prompt = binding.codingPromptEdit.text.toString().trim()
            if (prompt.isEmpty()) return@setOnClickListener
            binding.codingStatusText.text = "EDITH generating code..."
            lifecycleScope.launch {
                val res = locator.codingAgent.generateCodeSnippet(prompt, "Kotlin / Android", binding.codeEditorEdit.text.toString())
                res.fold(
                    onSuccess = {
                        binding.codeEditorEdit.setText(it)
                        binding.codingStatusText.text = "Generated code into editor."
                    },
                    onFailure = { binding.codingStatusText.text = "EDITH error: ${it.message}" }
                )
            }
        }

        binding.btnDebugCode.setOnClickListener {
            val err = binding.codingPromptEdit.text.toString().trim().ifBlank { "Check for bugs, null safety, and missing imports." }
            binding.codingStatusText.text = "EDITH debugging..."
            lifecycleScope.launch {
                val res = locator.codingAgent.debugAndFixCode(currentFilePath ?: "Main.kt", binding.codeEditorEdit.text.toString(), err)
                res.fold(
                    onSuccess = {
                        binding.codeEditorEdit.setText(it)
                        binding.codingStatusText.text = "Debugged and updated editor buffer."
                    },
                    onFailure = { binding.codingStatusText.text = "Debug failed: ${it.message}" }
                )
            }
        }

        binding.btnSaveFile.setOnClickListener {
            val proj = currentProject ?: return@setOnClickListener
            val rel = currentFilePath ?: return@setOnClickListener
            val res = locator.fileOps.writeProjectFile(File(proj.rootPath), rel, binding.codeEditorEdit.text.toString())
            res.fold(
                onSuccess = { Toast.makeText(this, "Saved $rel", Toast.LENGTH_SHORT).show() },
                onFailure = { Toast.makeText(this, "Save failed: ${it.message}", Toast.LENGTH_LONG).show() }
            )
        }

        binding.btnValidateProject.setOnClickListener {
            val proj = currentProject ?: return@setOnClickListener
            val issues = locator.codingAgent.validateProjectTree(File(proj.rootPath))
            binding.codingStatusText.text = if (issues.isEmpty()) {
                "Static inspection passed: 0 errors, 0 warnings across ${currentFiles.size} files."
            } else {
                issues.joinToString("\n") { "[${it.severity}] ${it.file}: ${it.message}" }
            }
        }

        binding.btnExportCodeAssist.setOnClickListener {
            val proj = currentProject ?: return@setOnClickListener
            val res = locator.fileOps.exportProjectAsZip(File(proj.rootPath), proj.name, codeAssistCompatible = true)
            binding.codingStatusText.text = res.fold(
                onSuccess = { "Exported CodeAssist-compatible ZIP:\n${it.absolutePath}" },
                onFailure = { "Export failed: ${it.message}" }
            )
        }
    }

    private fun loadProjectFiles(proj: ProjectEntity) {
        currentFiles = locator.fileOps.listRelativeFiles(File(proj.rootPath))
        binding.fileSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, currentFiles)
        binding.codingStatusText.text = "Loaded ${proj.name}: ${currentFiles.size} files."
    }
}
