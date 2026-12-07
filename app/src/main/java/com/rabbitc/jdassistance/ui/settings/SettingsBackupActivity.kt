package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.databinding.ActivitySettingsBackupBinding
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 本地备份：导出走系统分享，导入走系统文件选择器。 */
class SettingsBackupActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsBackupBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(this, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBackupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnExport.setOnClickListener { vm.exportBackup(this) }
        binding.btnImport.setOnClickListener { importPicker.launch(arrayOf("application/json", "text/plain", "*/*")) }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }
}
