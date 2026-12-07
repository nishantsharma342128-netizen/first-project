package com.friday.assistant.ui.automation

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.friday.assistant.data.local.entity.AutomationRuleEntity
import com.friday.assistant.databinding.ActivityAutomationDashboardBinding
import com.friday.assistant.databinding.ItemListCardBinding
import com.friday.assistant.service.FridayAssistantService
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.UUID

class AutomationDashboardActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityAutomationDashboardBinding
    private lateinit var adapter: RuleAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAutomationDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = RuleAdapter { rule ->
            lifecycleScope.launch {
                locator.database.automationDao().update(rule.copy(enabled = !rule.enabled))
            }
        }
        binding.automationRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.automationRecyclerView.adapter = adapter

        lifecycleScope.launch {
            locator.database.automationDao().observeAll().collectLatest { adapter.submit(it) }
        }

        binding.btnAddAutomationRule.setOnClickListener {
            val name = binding.ruleNameEdit.text.toString().trim().ifBlank { "Scheduled Briefing" }
            val prompt = binding.rulePromptEdit.text.toString().trim().ifBlank { "Summarize pending tasks and weather." }
            val mins = binding.ruleIntervalEdit.text.toString().toLongOrNull()?.coerceAtLeast(15L) ?: 60L
            val reqApproval = binding.ruleRequireApprovalSwitch.isChecked
            lifecycleScope.launch {
                locator.database.automationDao().upsert(
                    AutomationRuleEntity(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        triggerType = "INTERVAL",
                        intervalMinutes = mins,
                        actionPrompt = prompt,
                        requiresApproval = reqApproval
                    )
                )
                binding.automationStatusText.text = "Saved rule '$name' (every ${mins}m)."
            }
        }

        binding.btnStartAssistantService.setOnClickListener {
            val intent = Intent(this, FridayAssistantService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            binding.automationStatusText.text = "Started FRIDAY Background Assistant Foreground Service."
        }

        binding.btnPollTelegram.setOnClickListener {
            lifecycleScope.launch {
                val tool = locator.toolRegistry.get("telegram_bot") ?: return@launch
                val res = tool.execute(mapOf("action" to "poll"))
                binding.automationStatusText.text = res.output
            }
        }
    }

    private class RuleAdapter(private val onToggle: (AutomationRuleEntity) -> Unit) : RecyclerView.Adapter<RuleAdapter.VH>() {
        private val items = mutableListOf<AutomationRuleEntity>()
        fun submit(list: List<AutomationRuleEntity>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        class VH(val b: ItemListCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemListCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val r = items[position]
            holder.b.cardTitleText.text = r.name
            holder.b.cardBadgeText.text = "${if (r.enabled) "ACTIVE" else "PAUSED"} • ${r.intervalMinutes}m • ${r.lastStatus}"
            holder.b.cardBodyText.text = r.actionPrompt
            holder.b.root.setOnClickListener { onToggle(r) }
        }
    }
}
