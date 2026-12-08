package com.rabbitc.jdassistance.ui.resume

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.jdassistance.R
import com.rabbitc.jdassistance.databinding.ActivityResumeStructureBinding
import com.rabbitc.jdassistance.databinding.ItemCustomSectionBinding
import com.rabbitc.jdassistance.databinding.ItemResumeEntryBinding
import com.rabbitc.jdassistance.domain.resume.ResumeCustomSection
import com.rabbitc.jdassistance.domain.resume.ResumeEntry
import com.rabbitc.jdassistance.domain.resume.ResumeSection
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import com.rabbitc.jdassistance.domain.resume.withoutCustomSection
import com.rabbitc.jdassistance.domain.resume.withoutEntry
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 简历结构：三类条目用 RecyclerView + item XML，Activity 不创建任何 View。 */
class ResumeStructureActivity : BaseActivity() {
    private lateinit var binding: ActivityResumeStructureBinding
    private val vm: ResumeStructureViewModel by viewModels {
        vmFactory { ResumeStructureViewModel(application) }
    }

    private var current = ResumeStructure.EMPTY
    private var filled = false

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            vm.importStructure(text)
        }
    }

    private val projectAdapter = EntryAdapter(
        { openEntry(ResumeSection.PROJECT, it) },
        { confirmDeleteEntry(ResumeSection.PROJECT, it) },
    )
    private val workAdapter = EntryAdapter(
        { openEntry(ResumeSection.WORK, it) },
        { confirmDeleteEntry(ResumeSection.WORK, it) },
    )
    private val schoolAdapter = EntryAdapter(
        { openEntry(ResumeSection.SCHOOL, it) },
        { confirmDeleteEntry(ResumeSection.SCHOOL, it) },
    )
    private val customAdapter = SectionAdapter(
        { openSection(it) },
        { confirmDeleteSection(it) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResumeStructureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        listOf(binding.projectList, binding.workList, binding.schoolList, binding.customSectionList).forEach { rv ->
            rv.layoutManager = LinearLayoutManager(this)
            rv.isNestedScrollingEnabled = false
        }
        binding.projectList.adapter = projectAdapter
        binding.workList.adapter = workAdapter
        binding.schoolList.adapter = schoolAdapter
        binding.customSectionList.adapter = customAdapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveStructure.setOnClickListener { vm.saveStructure(collect()) }
        binding.btnGenerate.setOnClickListener { vm.generateDraft(collect()) }
        binding.btnOpenDraft.setOnClickListener { startActivity(Intent(this, ResumeDraftActivity::class.java)) }
        binding.btnImportJson.setOnClickListener {
            importPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        binding.btnAddProject.setOnClickListener { openEntry(ResumeSection.PROJECT, -1) }
        binding.btnAddWork.setOnClickListener { openEntry(ResumeSection.WORK, -1) }
        binding.btnAddSchool.setOnClickListener { openEntry(ResumeSection.SCHOOL, -1) }
        binding.btnAddOtherSection.setOnClickListener { openSection(-1) }

        observe()
    }

    /** 删除前必须确认；用 collect() 保留用户尚未保存的表单字段，只移除目标条目。 */
    private fun confirmDeleteEntry(section: ResumeSection, index: Int) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_entry_confirm_title)
            .setMessage(R.string.delete_entry_confirm_message)
            .setNegativeButton(R.string.delete_cancel, null)
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                vm.saveStructure(collect().withoutEntry(section, index))
            }
            .show()
    }

    private fun confirmDeleteSection(index: Int) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_section_confirm_title)
            .setMessage(R.string.delete_section_confirm_message)
            .setNegativeButton(R.string.delete_cancel, null)
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                vm.saveStructure(collect().withoutCustomSection(index))
            }
            .show()
    }

    private fun openSection(index: Int) {
        startActivity(
            Intent(this, ResumeOtherSectionActivity::class.java)
                .putExtra("index", index)
                .putExtra("structure", ResumeStructure.toJson(collect())),
        )
    }

    private fun openEntry(section: ResumeSection, index: Int) {
        startActivity(
            Intent(this, ResumeEntryEditActivity::class.java)
                .putExtra("section", section.name)
                .putExtra("index", index)
                .putExtra("structure", ResumeStructure.toJson(collect())),
        )
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.structure.collect { s ->
                    current = s
                    projectAdapter.submit(s.projects)
                    workAdapter.submit(s.work)
                    schoolAdapter.submit(s.school)
                    customAdapter.submit(s.customSections)
                } }
                launch { vm.loaded.collect { ready ->
                    if (ready && !filled) {
                        current = vm.structure.value
                        fill(current)
                        filled = true
                    }
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
                launch { vm.reloadToken.collect { token ->
                    if (token > 0) {
                        current = vm.structure.value
                        fill(current)
                        filled = true
                    }
                } }
            }
        }
    }

    private fun fill(s: ResumeStructure) {
        binding.sName.setText(s.name)
        binding.sIntention.setText(s.intention)
        binding.sCity.setText(s.city)
        binding.sPhone.setText(s.phone)
        binding.sEmail.setText(s.email)
        binding.sMajor.setText(s.major)
        binding.sEducation.setText(s.education)
        binding.sWorkYears.setText(s.workYears)
        binding.sStrengths.setText(s.strengths.joinToString("\n"))
    }

    private fun text(value: android.widget.EditText): String = value.text?.toString()?.trim().orEmpty()

    private fun collect(): ResumeStructure = current.copy(
        name = text(binding.sName),
        intention = text(binding.sIntention),
        city = text(binding.sCity),
        phone = text(binding.sPhone),
        email = text(binding.sEmail),
        major = text(binding.sMajor),
        education = text(binding.sEducation),
        workYears = text(binding.sWorkYears),
        strengths = binding.sStrengths.text?.toString().orEmpty()
            .lines().map { it.trim() }.filter { it.isNotBlank() },
        customSections = current.customSections,
    )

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

    private class SectionAdapter(
        private val onClick: (Int) -> Unit,
        private val onDelete: (Int) -> Unit,
    ) : RecyclerView.Adapter<SectionAdapter.VH>() {
        private val items = mutableListOf<ResumeCustomSection>()

        fun submit(list: List<ResumeCustomSection>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemCustomSectionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val section = items[position]
            holder.binding.sectionTitle.text = section.name.ifBlank { "（未命名分区）" }
            holder.binding.sectionSub.text = "${section.entries.size} 条经历 · 点开编辑"
            holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
            holder.binding.sectionDelete.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDelete(pos)
            }
        }

        class VH(val binding: ItemCustomSectionBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
