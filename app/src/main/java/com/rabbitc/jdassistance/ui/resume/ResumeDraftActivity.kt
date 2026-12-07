package com.rabbitc.jdassistance.ui.resume

import android.content.Intent
import android.os.Bundle
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.jdassistance.data.db.MasterResumeEntity
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.databinding.ActivityResumeDraftBinding
import com.rabbitc.jdassistance.domain.resume.ResumeRenderer
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import com.rabbitc.jdassistance.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** md 主稿全屏编辑：从结构生成底稿、保存新版本、导出 A4 PDF。 */
class ResumeDraftActivity : BaseActivity() {
    private lateinit var binding: ActivityResumeDraftBinding
    private val repo by lazy { AppRepository.get(application) }
    private var version = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResumeDraftBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveDraft.setOnClickListener { save() }
        binding.btnRegenerate.setOnClickListener { regenerate() }
        binding.btnExportPdf.setOnClickListener { exportPdf() }

        lifecycleScope.launch {
            val current = repo.resume.first() ?: MasterResumeEntity()
            version = current.version
            binding.draftTitle.text = "md 主稿 v${current.version}"
            binding.draftText.setText(current.rawText)
        }
    }

    private fun status(message: String) {
        binding.statusBanner.isVisible = true
        binding.statusBanner.text = message
    }

    private fun save() {
        lifecycleScope.launch {
            runCatching { repo.saveResume(binding.draftText.text?.toString().orEmpty()) }
                .onSuccess {
                    version = it.version
                    binding.draftTitle.text = "md 主稿 v${it.version}"
                    status("已保存为新版本 v${it.version}")
                }
                .onFailure { status(it.message ?: "保存失败") }
        }
    }

    private fun regenerate() {
        lifecycleScope.launch {
            val current = repo.resume.first() ?: MasterResumeEntity()
            val struct = ResumeStructure.from(current.structuredJson)
            if (struct == ResumeStructure.EMPTY) {
                status("还没有结构化事实，先去「简历结构」添加经历")
            } else {
                binding.draftText.setText(ResumeRenderer.render(struct))
                status("已按结构生成底稿，确认后点右上角保存")
            }
        }
    }

    private fun exportPdf() {
        lifecycleScope.launch {
            val text = binding.draftText.text?.toString().orEmpty()
            if (text.isBlank()) {
                status("主稿为空，没有可导出的内容")
                return@launch
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    ResumePdfExporter.export(this@ResumeDraftActivity, text, version)
                }
            }.onSuccess { result ->
                val uri = FileProvider.getUriForFile(
                    this@ResumeDraftActivity, "${packageName}.fileprovider", result.file,
                )
                startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/pdf")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }.onFailure { status(it.message ?: "导出失败") }
        }
    }
}
