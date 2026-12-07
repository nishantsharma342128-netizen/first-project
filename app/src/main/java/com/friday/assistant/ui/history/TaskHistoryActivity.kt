package com.friday.assistant.ui.history

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.friday.assistant.data.local.entity.TaskEntity
import com.friday.assistant.data.local.entity.TaskLogEntity
import com.friday.assistant.databinding.ActivityTaskHistoryBinding
import com.friday.assistant.databinding.ItemListCardBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class TaskHistoryActivity : BaseFridayActivity() {
    private lateinit var binding: ActivityTaskHistoryBinding
    private val taskAdapter = TaskAdapter()
    private val logAdapter = LogAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTaskHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tasksRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.tasksRecyclerView.adapter = taskAdapter
        binding.logsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.logsRecyclerView.adapter = logAdapter

        lifecycleScope.launch {
            locator.database.taskDao().observeAllTasks().collectLatest { taskAdapter.submit(it) }
        }
        lifecycleScope.launch {
            locator.database.taskDao().observeRecentLogs(60).collectLatest { logAdapter.submit(it) }
        }
    }

    private class TaskAdapter : RecyclerView.Adapter<TaskAdapter.VH>() {
        private val items = mutableListOf<TaskEntity>()
        fun submit(list: List<TaskEntity>) { items.clear(); items.addAll(list); notifyDataSetChanged() }
        class VH(val b: ItemListCardBinding) : RecyclerView.ViewHolder(b.root)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemListCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(holder: VH, position: Int) {
            val t = items[position]
            holder.b.cardTitleText.text = t.title
            holder.b.cardBadgeText.text = "${t.status} • Step ${t.currentStepIndex}/${t.totalSteps}"
            holder.b.cardBodyText.text = t.verifiedSummary.ifBlank { t.goal }
        }
    }

    private class LogAdapter : RecyclerView.Adapter<LogAdapter.VH>() {
        private val items = mutableListOf<TaskLogEntity>()
        fun submit(list: List<TaskLogEntity>) { items.clear(); items.addAll(list); notifyDataSetChanged() }
        class VH(val b: ItemListCardBinding) : RecyclerView.ViewHolder(b.root)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemListCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(holder: VH, position: Int) {
            val l = items[position]
            holder.b.cardTitleText.text = l.stepName
            holder.b.cardBadgeText.text = l.level
            holder.b.cardBodyText.text = l.detail
        }
    }
}
