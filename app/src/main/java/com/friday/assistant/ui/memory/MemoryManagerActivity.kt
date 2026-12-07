package com.friday.assistant.ui.memory

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.friday.assistant.data.local.entity.MemoryEntity
import com.friday.assistant.databinding.ActivityMemoryManagerBinding
import com.friday.assistant.databinding.ItemListCardBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MemoryManagerActivity : BaseFridayActivity() {
    private lateinit var binding: ActivityMemoryManagerBinding
    private lateinit var adapter: MemoryAdapter
    private var allMemories = listOf<MemoryEntity>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMemoryManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MemoryAdapter { mem ->
            MaterialAlertDialogBuilder(this)
                .setTitle("Delete Memory?")
                .setMessage("${mem.key}: ${mem.content}")
                .setPositiveButton("Delete") { _, _ ->
                    lifecycleScope.launch { locator.memoryEngine.forget(mem) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        binding.memoryRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.memoryRecyclerView.adapter = adapter

        lifecycleScope.launch {
            locator.memoryEngine.observeMemories().collectLatest { items ->
                allMemories = items
                adapter.submit(items)
            }
        }

        binding.btnSaveMemory.setOnClickListener {
            val key = binding.memoryKeyEdit.text.toString().trim()
            val content = binding.memoryContentEdit.text.toString().trim()
            if (key.isEmpty() || content.isEmpty()) {
                Toast.makeText(this, "Enter both key and memory content.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            lifecycleScope.launch {
                locator.memoryEngine.remember("USER_FACT", key, content, importance = 4, source = "MANUAL")
                binding.memoryKeyEdit.setText("")
                binding.memoryContentEdit.setText("")
            }
        }

        binding.btnSearchMemory.setOnClickListener {
            val q = binding.memoryContentEdit.text.toString().trim().ifBlank { binding.memoryKeyEdit.text.toString().trim() }
            if (q.isEmpty()) {
                adapter.submit(allMemories)
            } else {
                adapter.submit(allMemories.filter {
                    it.key.contains(q, true) || it.content.contains(q, true) || it.category.contains(q, true)
                })
            }
        }
    }

    private class MemoryAdapter(private val onClick: (MemoryEntity) -> Unit) : RecyclerView.Adapter<MemoryAdapter.VH>() {
        private val items = mutableListOf<MemoryEntity>()
        fun submit(list: List<MemoryEntity>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        class VH(val b: ItemListCardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemListCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.b.cardTitleText.text = item.key
            holder.b.cardBadgeText.text = "${item.category} • Importance ${item.importance}/5 • ${item.source}"
            holder.b.cardBodyText.text = item.content
            holder.b.root.setOnClickListener { onClick(item) }
        }
    }
}
