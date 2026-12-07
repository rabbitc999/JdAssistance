package com.rabbitc.jdassistance.ui.resume

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.jdassistance.data.repo.PdfTemplateStore
import com.rabbitc.jdassistance.databinding.ActivityResumeBinding
import com.rabbitc.jdassistance.databinding.ItemResumePatchBinding
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import com.rabbitc.jdassistance.domain.resume.ResumePatch
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 主简历：界面在 activity_resume.xml，diff 列表用 RecyclerView + item_resume_patch.xml。 */
class ResumeActivity : BaseActivity() {
    private lateinit var binding: ActivityResumeBinding
    private val jobId: Long by lazy { intent.getLongExtra("jobId", 0L) }
    private val vm: ResumeViewModel by viewModels { vmFactory { ResumeViewModel(application, jobId) } }

    private val patchAdapter by lazy {
        PatchAdapter(selected = { vm.selected.value }, onToggle = { index -> vm.toggle(index) })
    }

    /** collect 时缓存主稿，导出 PDF 不依赖 Flow 的同步读值。 */
    private var currentResume: com.rabbitc.jdassistance.data.db.MasterResumeEntity? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResumeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.patchList.layoutManager = LinearLayoutManager(this)
        binding.patchList.adapter = patchAdapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { vm.save(binding.resumeText.text?.toString().orEmpty()) }
        binding.btnSuggest.setOnClickListener { vm.suggest() }
        binding.btnApply.setOnClickListener { vm.apply() }
        binding.btnExportPdf.setOnClickListener { exportPdf() }
        binding.btnStructure.setOnClickListener { startActivity(Intent(this, ResumeStructureActivity::class.java)) }
        binding.btnDraft.setOnClickListener { startActivity(Intent(this, ResumeDraftActivity::class.java)) }

        observe()
    }

    private fun exportPdf() {
        val current = currentResume ?: return
        runCatching {
            val result = ResumePdfExporter.export(
                this, current.rawText, PdfTemplates.find(PdfTemplateStore.current(this)),
            )
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", result.file)
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }.onFailure { vm.reportStatus(it.message ?: "导出失败") }
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.resume.collect { r ->
                    currentResume = r
                    if (r != null && binding.resumeText.text.isNullOrBlank()) {
                        binding.resumeText.setText(r.rawText)
                    }
                    binding.resumeLength.text = "${binding.resumeText.text?.length ?: 0} 字"
                    binding.btnExportPdf.isEnabled = r != null
                } }
                launch { vm.patches.collect { patches ->
                    binding.diffTitle.isVisible = patches.isNotEmpty()
                    binding.btnApply.isVisible = patches.isNotEmpty()
                    binding.patchList.isVisible = patches.isNotEmpty()
                    patchAdapter.submit(patches)
                } }
                launch { vm.selected.collect { patchAdapter.notifyDataSetChanged() } }
                launch { vm.busy.collect {
                    binding.btnSuggest.isEnabled = !it
                    binding.btnSuggest.text = if (it) "生成中…" else "按 JD 生成改写"
                    binding.btnApply.isEnabled = !it
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = !s.isNullOrBlank()
                    binding.statusBanner.text = s.orEmpty()
                } }
            }
        }
    }
}

private class PatchAdapter(
    private val selected: () -> Set<Int>,
    private val onToggle: (Int) -> Unit,
) : RecyclerView.Adapter<PatchAdapter.VH>() {
    private val items = mutableListOf<ResumePatch>()

    fun submit(list: List<ResumePatch>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemResumePatchBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val patch = items[position]
        holder.binding.patchTitle.text = "[${patch.section}] ${patch.reason}"
        holder.binding.patchFacts.isVisible = patch.factIds.isNotEmpty()
        holder.binding.patchFacts.text = "引用事实：${patch.factIds.joinToString("、")}"
        holder.binding.patchBefore.text = "原文：${patch.before}"
        holder.binding.patchAfter.text = "改后：${patch.after}"
        holder.binding.patchCheck.setOnCheckedChangeListener(null)
        holder.binding.patchCheck.isChecked = position in selected()
        holder.binding.patchCheck.setOnCheckedChangeListener { _, _ -> onToggle(position) }
    }

    class VH(val binding: ItemResumePatchBinding) : RecyclerView.ViewHolder(binding.root)
}
