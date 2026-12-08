package com.rabbitc.jdassistance.ui.resume

import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import com.rabbitc.jdassistance.R
import androidx.lifecycle.lifecycleScope
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.databinding.ActivityResumeEntryEditBinding
import com.rabbitc.jdassistance.domain.resume.ResumeEntry
import com.rabbitc.jdassistance.domain.resume.ResumeRenderer
import com.rabbitc.jdassistance.domain.resume.ResumeSection
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import com.rabbitc.jdassistance.domain.resume.withoutEntry
import com.rabbitc.jdassistance.ui.base.BaseActivity
import kotlinx.coroutines.launch
import java.util.UUID

/** 单条经历编辑：保存即写事实库并升版本，返回后结构页重新收集 Flow。 */
class ResumeEntryEditActivity : BaseActivity() {
    private lateinit var binding: ActivityResumeEntryEditBinding
    private val section: ResumeSection by lazy {
        ResumeSection.from(intent.getStringExtra("section").orEmpty())
    }
    private val index: Int by lazy { intent.getIntExtra("index", -1) }
    private val sectionIndex: Int by lazy { intent.getIntExtra("sectionIndex", -1) }
    private val structure: ResumeStructure by lazy {
        ResumeStructure.from(intent.getStringExtra("structure"))
    }
    private val repo by lazy { AppRepository.get(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResumeEntryEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveEntry.setOnClickListener { save() }
        binding.btnDeleteEntry.isVisible = index in entriesOf(structure).indices
        binding.btnDeleteEntry.setOnClickListener { confirmDelete() }

        val entries = entriesOf(structure)
        entries.getOrNull(index)?.let { entry ->
            binding.eTitle.setText(entry.title)
            binding.eRole.setText(entry.role)
            val (start, end) = ResumeRenderer.splitPeriod(entry.period)
            binding.eStart.setText(start)
            binding.eEnd.setText(end)
            binding.eDetail.setText(entry.detail)
            binding.eTags.setText(entry.tags)
        }
    }

    private fun entriesOf(s: ResumeStructure): List<ResumeEntry> = when (section) {
        ResumeSection.PROJECT -> s.projects
        ResumeSection.WORK -> s.work
        ResumeSection.SCHOOL -> s.school
        ResumeSection.CUSTOM -> s.customSections.getOrNull(sectionIndex)?.entries.orEmpty()
    }

    private fun text(value: android.widget.EditText): String = value.text?.toString()?.trim().orEmpty()

    private fun confirmDelete() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_entry_confirm_title)
            .setMessage(R.string.delete_entry_confirm_message)
            .setNegativeButton(R.string.delete_cancel, null)
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                lifecycleScope.launch {
                    runCatching {
                        repo.saveResumeStructure(structure.withoutEntry(section, index, sectionIndex))
                    }.onSuccess {
                        Toast.makeText(this@ResumeEntryEditActivity, "已删除", Toast.LENGTH_SHORT).show()
                        finish()
                    }.onFailure {
                        binding.statusBanner.isVisible = true
                        binding.statusBanner.text = it.message ?: "删除失败"
                    }
                }
            }
            .show()
    }

    private fun save() {
        val title = text(binding.eTitle)
        if (title.isBlank()) {
            binding.statusBanner.isVisible = true
            binding.statusBanner.text = "名称不能为空"
            return
        }
        val entry = ResumeEntry(
            id = entriesOf(structure).getOrNull(index)?.id?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString(),
            title = title,
            role = text(binding.eRole),
            period = ResumeRenderer.periodOf(text(binding.eStart), text(binding.eEnd)),
            detail = binding.eDetail.text?.toString().orEmpty().trim(),
            tags = text(binding.eTags),
        )
        val next = entriesOf(structure).toMutableList().apply {
            if (index in indices) this[index] = entry else add(entry)
        }
        val updated = when (section) {
            ResumeSection.PROJECT -> structure.copy(projects = next)
            ResumeSection.WORK -> structure.copy(work = next)
            ResumeSection.SCHOOL -> structure.copy(school = next)
            ResumeSection.CUSTOM -> structure.copy(
                customSections = structure.customSections.mapIndexed { i, custom ->
                    if (i == sectionIndex) custom.copy(entries = next) else custom
                },
            )
        }
        lifecycleScope.launch {
            runCatching { repo.saveResumeStructure(updated) }
                .onSuccess {
                    Toast.makeText(this@ResumeEntryEditActivity, "已保存", Toast.LENGTH_SHORT).show()
                    finish()
                }
                .onFailure {
                    binding.statusBanner.isVisible = true
                    binding.statusBanner.text = it.message ?: "保存失败"
                }
        }
    }
}
