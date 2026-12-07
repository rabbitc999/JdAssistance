package com.rabbitc.jdassistance.ui.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.data.repo.PdfTemplateStore
import com.rabbitc.jdassistance.databinding.ActivitySettingsBinding
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import com.rabbitc.jdassistance.domain.score.ScoreWeights
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/**
 * 设置主页：只做导航与一行摘要。界面结构全部在 activity_settings.xml，
 * 这里不创建任何 View。
 */
class SettingsActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.rowProfile.setOnClickListener { open(SettingsProfileActivity::class.java) }
        binding.rowCommute.setOnClickListener { open(SettingsCommuteActivity::class.java) }
        binding.rowPalette.setOnClickListener { open(SettingsPaletteActivity::class.java) }
        binding.rowPdfTemplate.setOnClickListener { open(SettingsPdfTemplateActivity::class.java) }
        binding.rowAi.setOnClickListener { open(SettingsAiActivity::class.java) }
        binding.rowWeights.setOnClickListener { open(SettingsWeightsActivity::class.java) }
        binding.rowTemplates.setOnClickListener { open(SettingsTemplatesActivity::class.java) }
        binding.rowBackup.setOnClickListener { open(SettingsBackupActivity::class.java) }

        observe()
    }

    override fun onResume() {
        super.onResume()
        binding.pdfTemplateSummary.text = "当前：${PdfTemplates.find(PdfTemplateStore.current(this)).label}"
    }

    private fun open(clazz: Class<*>) = startActivity(Intent(this, clazz))

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.profile.collect { p ->
                    binding.profileSummary.text = when {
                        p == null -> "城市、住处地铁站、通勤上限"
                        p.city.isBlank() && p.homeStation.isBlank() -> "还没填，点进去补齐"
                        else -> listOf(p.city, p.homeStation, "通勤上限 ${p.commuteMaxMinutes} 分")
                            .filter { it.isNotBlank() }.joinToString(" · ")
                    }
                } }
                launch { vm.palette.collect { binding.paletteSummary.text = "当前：${it.label}" } }
                launch { vm.providers.collect { list ->
                    binding.aiSummary.text = if (list.isEmpty()) {
                        "还没配置，点进去接一个"
                    } else {
                        val def = list.firstOrNull { it.isDefault } ?: list.first()
                        "${def.name} · ${def.model}"
                    }
                } }
                launch { vm.weights.collect { w ->
                    binding.weightsSummary.text = summary(w)
                } }
            }
        }
    }

    private fun summary(w: ScoreWeights): String =
        "通勤 ${w.commute} · 薪资 ${w.salary} · 匹配 ${w.match} · 成长 ${w.growth} · 风险 ${w.risk}"
}
