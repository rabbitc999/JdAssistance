package com.rabbitc.jdassistance.ui.resume

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.jdassistance.R
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.databinding.ActivityResumeOtherSectionBinding
import com.rabbitc.jdassistance.databinding.ItemResumeEntryBinding
import com.rabbitc.jdassistance.domain.resume.ResumeCustomSection
import com.rabbitc.jdassistance.domain.resume.ResumeEntry
import com.rabbitc.jdassistance.domain.resume.ResumeSection
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import com.rabbitc.jdassistance.domain.resume.withoutEntry
import com.rabbitc.jdassistance.ui.base.BaseActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 自定义经历分区：名字可任意（社团、志愿者、证书……），条目复用统一的经历编辑器。
 * 分区每条改动都即时升版本；空分区和空名不会进入渲染后的主稿。
 */
class ResumeOtherSectionActivity : BaseActivity() {
    private lateinit var binding: ActivityResumeOtherSectionBinding
    private val repo by lazy { AppRepository.get(application) }
    private val adapter = EntryAdapter(
        { openEntry(it) },
        { confirmDeleteEntry(it) },
    )

    private var structure = ResumeStructure.EMPTY
    private var sectionIndex = -1
    private var nameFilled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResumeOtherSectionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.sectionEntryList.layoutManager = LinearLayoutManager(this)
        binding.sectionEntryList.isNestedScrollingEnabled = false
        binding.sectionEntryList.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveSection.setOnClickListener { saveName() }
        binding.btnDeleteSection.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_section_confirm_title)
                .setMessage(R.string.delete_section_confirm_message)
                .setNegativeButton(R.string.delete_cancel, null)
                .setPositiveButton(R.string.delete_confirm) { _, _ -> deleteSection() }
                .show()
        }
        binding.btnAddEntry.setOnClickListener { openEntry(-1) }
        binding.chipClub.setOnClickListener { fillName("社团经历") }
        binding.chipAward.setOnClickListener { fillName("竞赛获奖") }
        binding.chipCertificate.setOnClickListener { fillName("资格证书") }
        binding.chipIntern.setOnClickListener { fillName("实习经历") }

        sectionIndex = intent.getIntExtra("index", -1)
        structure = ResumeStructure.from(intent.getStringExtra("structure"))
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val incoming = ResumeStructure.from(intent.getStringExtra("structure"))
            val loaded = repo.resume.first()?.let { ResumeStructure.from(it.structuredJson) } ?: incoming
            structure = loaded
            sectionIndex = ensureSection()
            if (!nameFilled) {
                binding.sSectionName.setText(currentName())
                nameFilled = true
            }
            adapter.submit(currentEntries())
        }
    }

    /** 新建分区先落一个空分区拿到稳定索引，之后名字和条目都按索引改。 */
    private suspend fun ensureSection(): Int {
        if (sectionIndex in structure.customSections.indices) return sectionIndex
        val saved = repo.saveResumeStructure(
            structure.copy(customSections = structure.customSections + ResumeCustomSection()),
        )
        structure = ResumeStructure.from(saved.structuredJson)
        return structure.customSections.lastIndex
    }

    private fun currentName(): String =
        structure.customSections.getOrNull(sectionIndex)?.name.orEmpty()

    private fun currentEntries(): List<ResumeEntry> =
        structure.customSections.getOrNull(sectionIndex)?.entries.orEmpty()

    private fun text(value: android.widget.EditText): String =
        value.text?.toString()?.trim().orEmpty()

    private fun fillName(name: String) {
        binding.sSectionName.setText(name)
        binding.sSectionName.setSelection(name.length)
    }

    private fun withName(name: String): ResumeStructure {
        val sections = structure.customSections.toMutableList()
        if (sectionIndex !in sections.indices) return structure
        sections[sectionIndex] = sections[sectionIndex].copy(name = name)
        return structure.copy(customSections = sections)
    }

    /** 打开条目编辑前把输入框里的分区名落库，避免返回后被库里的旧名覆盖。 */
    private suspend fun persistName() {
        val name = text(binding.sSectionName)
        if (name == currentName()) return
        val saved = repo.saveResumeStructure(withName(name))
        structure = ResumeStructure.from(saved.structuredJson)
    }

    private fun saveName() {
        val name = text(binding.sSectionName)
        if (name.isBlank()) {
            showStatus("先填分区名称")
            return
        }
        lifecycleScope.launch {
            runCatching {
                repo.saveResumeStructure(withName(name))
            }.onSuccess {
                Toast.makeText(this@ResumeOtherSectionActivity, "已保存", Toast.LENGTH_SHORT).show()
                finish()
            }.onFailure { showStatus(it.message ?: "保存失败") }
        }
    }

    private fun deleteSection() {
        lifecycleScope.launch {
            val sections = structure.customSections.toMutableList()
            if (sectionIndex in sections.indices) sections.removeAt(sectionIndex)
            runCatching { repo.saveResumeStructure(structure.copy(customSections = sections)) }
                .onSuccess {
                    Toast.makeText(this@ResumeOtherSectionActivity, "分区已删除", Toast.LENGTH_SHORT).show()
                    finish()
                }
                .onFailure { showStatus(it.message ?: "删除失败") }
        }
    }

    /** 删条目前先把输入框里的分区名落库，避免删除操作把用户的改名吞掉。 */
    private fun confirmDeleteEntry(index: Int) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_entry_confirm_title)
            .setMessage(R.string.delete_entry_confirm_message)
            .setNegativeButton(R.string.delete_cancel, null)
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                lifecycleScope.launch {
                    runCatching {
                        persistName()
                        repo.saveResumeStructure(structure.withoutEntry(ResumeSection.CUSTOM, index, sectionIndex))
                    }.onSuccess {
                        structure = ResumeStructure.from(it.structuredJson)
                        adapter.submit(currentEntries())
                        Toast.makeText(this@ResumeOtherSectionActivity, "已删除", Toast.LENGTH_SHORT).show()
                    }.onFailure { showStatus(it.message ?: "删除失败") }
                }
            }
            .show()
    }

    private fun openEntry(index: Int) {
        if (text(binding.sSectionName).isBlank()) {
            showStatus("先填分区名称")
            return
        }
        lifecycleScope.launch {
            runCatching { persistName() }
                .onFailure { showStatus(it.message ?: "保存分区名失败"); return@launch }
            startActivity(
                Intent(this@ResumeOtherSectionActivity, ResumeEntryEditActivity::class.java)
                    .putExtra("section", ResumeSection.CUSTOM.name)
                    .putExtra("sectionIndex", sectionIndex)
                    .putExtra("index", index)
                    .putExtra("structure", ResumeStructure.toJson(structure)),
            )
        }
    }

    private fun showStatus(message: String) {
        binding.statusBanner.isVisible = true
        binding.statusBanner.text = message
    }

    private class EntryAdapter(
        private val onClick: (Int) -> Unit,
        private val onDelete: (Int) -> Unit,
    ) : RecyclerView.Adapter<EntryAdapter.VH>() {
        private val items = mutableListOf<ResumeEntry>()

        fun submit(list: List<ResumeEntry>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemResumeEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = items[position]
            holder.binding.entryTitle.text = entry.title.ifBlank { "（未填名称）" }
            holder.binding.entrySub.text = listOf(entry.role, entry.period)
                .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "点开编辑" }
            holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
            holder.binding.entryDelete.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDelete(pos)
            }
        }

        class VH(val binding: ItemResumeEntryBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
