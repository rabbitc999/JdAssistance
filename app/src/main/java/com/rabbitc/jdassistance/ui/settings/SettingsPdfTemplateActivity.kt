package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import com.rabbitc.jdassistance.data.repo.PdfTemplateStore
import com.rabbitc.jdassistance.databinding.ActivitySettingsPdfTemplateBinding
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import com.rabbitc.jdassistance.ui.base.BaseActivity

/** 简历 PDF 模板选择：界面与三款样例预览全在 XML，这里只做选中状态与保存。 */
class SettingsPdfTemplateActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsPdfTemplateBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsPdfTemplateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnClassic.setOnClickListener { select(PdfTemplates.CLASSIC) }
        binding.btnModern.setOnClickListener { select(PdfTemplates.MODERN) }
        binding.btnCompact.setOnClickListener { select(PdfTemplates.COMPACT) }
        binding.cardClassic.setOnClickListener { select(PdfTemplates.CLASSIC) }
        binding.cardModern.setOnClickListener { select(PdfTemplates.MODERN) }
        binding.cardCompact.setOnClickListener { select(PdfTemplates.COMPACT) }

        render(PdfTemplateStore.current(this))
    }

    private fun select(id: String) {
        PdfTemplateStore.save(this, id)
        render(id)
    }

    private fun render(current: String) {
        binding.stateClassic.text = if (current == PdfTemplates.CLASSIC) "已选用" else "未选用"
        binding.stateModern.text = if (current == PdfTemplates.MODERN) "已选用" else "未选用"
        binding.stateCompact.text = if (current == PdfTemplates.COMPACT) "已选用" else "未选用"
    }
}
