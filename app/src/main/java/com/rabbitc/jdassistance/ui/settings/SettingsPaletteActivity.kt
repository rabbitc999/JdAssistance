package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.app.MainActivity
import com.rabbitc.jdassistance.app.PaletteId
import com.rabbitc.jdassistance.app.ThemeStyle
import com.rabbitc.jdassistance.databinding.ActivitySettingsPaletteBinding
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 配色样式：选中即保存并清栈重进首页，让每个 Activity 都用同一套 overlay。 */
class SettingsPaletteActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsPaletteBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsPaletteBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.rowSky.setOnClickListener { pick(PaletteId.SKY) }
        binding.rowMint.setOnClickListener { pick(PaletteId.MINT) }
        binding.rowAmber.setOnClickListener { pick(PaletteId.AMBER) }
        binding.rowTaro.setOnClickListener { pick(PaletteId.TARO) }
        binding.rowSakura.setOnClickListener { pick(PaletteId.SAKURA) }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.palette.collect { render(it) } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }

    private fun render(id: PaletteId) {
        binding.tagSky.isVisible = id == PaletteId.SKY
        binding.tagMint.isVisible = id == PaletteId.MINT
        binding.tagAmber.isVisible = id == PaletteId.AMBER
        binding.tagTaro.isVisible = id == PaletteId.TARO
        binding.tagSakura.isVisible = id == PaletteId.SAKURA
    }

    private fun pick(id: PaletteId) {
        if (id == vm.palette.value) {
            binding.statusBanner.isVisible = true
            binding.statusBanner.text = "已经是${id.label}"
            return
        }
        vm.savePalette(this, id)
        // 换 overlay 必须重建界面：清栈回首页，用户再从齿轮进设置即可看到新配色
        ThemeStyle.restartHome(this, MainActivity::class.java)
    }
}
