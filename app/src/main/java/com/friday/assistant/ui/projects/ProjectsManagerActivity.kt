package com.friday.assistant.ui.projects

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.data.local.entity.ProjectEntity
import com.friday.assistant.databinding.ActivityProjectsManagerBinding
import com.friday.assistant.databinding.ItemListCardBinding
import com.friday.assistant.ui.coding.CodingStudioActivity
import com.friday.assistant.ui.common.BaseFridayActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

class ProjectsManagerActivity : BaseFridayActivity() {
    private lateinit var binding: ActivityProjectsManagerBinding
    private lateinit var adapter: ProjectAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProjectsManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = ProjectAdapter { project -> showProjectOptions(project) }
        binding.projectsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.projectsRecyclerView.adapter = adapter

        lifecycleScope.launch {
            locator.database.projectDao().observeAll().collectLatest { list ->
                adapter.submit(list)
            }
        }
    }

    private fun showProjectOptions(project: ProjectEntity) {
        val options = arrayOf(
            "Open in EDITH Coding Studio",
            "Export Standard ZIP & Share",
            "Export CodeAssist-Compatible ZIP",
            "Delete Project (Approval Required)"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("${project.name} (v${project.versionName})")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startActivity(Intent(this, CodingStudioActivity::class.java))
                    1 -> exportAndShare(project, false)
                    2 -> exportAndShare(project, true)
                    3 -> confirmDelete(project)
                }
            }
            .show()
    }

    private fun exportAndShare(project: ProjectEntity, codeAssist: Boolean) {
        val res = locator.fileOps.exportProjectAsZip(File(project.rootPath), project.name, codeAssist)
        res.fold(
            onSuccess = { zipFile ->
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", zipFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "Export ${zipFile.name}"))
            },
            onFailure = { Toast.makeText(this, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        )
    }

    private fun confirmDelete(project: ProjectEntity) {
        lifecycleScope.launch {
            val approved = locator.security.requestApproval(
                title = "Delete Project '${project.name}'",
                description = "Permanently remove project files at ${project.rootPath}?",
                actionType = "DELETE_PROJECT",
                riskLevel = RiskLevel.IRREVERSIBLE,
                targetSummary = project.name
            )
            if (approved) {
                File(project.rootPath).deleteRecursively()
                locator.database.projectDao().delete(project)
                Toast.makeText(this@ProjectsManagerActivity, "Deleted ${project.name}.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private class ProjectAdapter(private val onClick: (ProjectEntity) -> Unit) : RecyclerView.Adapter<ProjectAdapter.VH>() {
        private val items = mutableListOf<ProjectEntity>()
        fun submit(list: List<ProjectEntity>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        class VH(val b: ItemListCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemListCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = items[position]
            holder.b.cardTitleText.text = p.name
            holder.b.cardBadgeText.text = "${p.type} • v${p.versionName} (${p.versionCode})"
            holder.b.cardBodyText.text = "${p.description}\nPath: ${p.rootPath}"
            holder.b.root.setOnClickListener { onClick(p) }
        }
    }
}
