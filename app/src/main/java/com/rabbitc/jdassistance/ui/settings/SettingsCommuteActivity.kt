package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import com.rabbitc.jdassistance.data.repo.CommuteSettings
import com.rabbitc.jdassistance.databinding.ActivitySettingsCommuteBinding
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 通勤助手：住处摘要 + 高德定位 + 手填兜底。界面全在 XML。 */
class SettingsCommuteActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsCommuteBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    private var keyInitialized = false
    private var profile: UserProfileEntity? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsCommuteBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveKey.setOnClickListener {
            vm.saveAmapKey(binding.amapKeyInput.text?.toString().orEmpty())
        }
        binding.btnClearKey.setOnClickListener {
            binding.amapKeyInput.setText("")
            vm.saveAmapKey("")
        }
        binding.btnResolve.setOnClickListener {
            vm.resolveHome(
                binding.addressInput.text?.toString().orEmpty(),
                profile?.city.orEmpty(),
            )
        }
        binding.btnSaveCommute.setOnClickListener {
            vm.saveCommute(
                CommuteSettings(
                    homeStation = binding.stationInput.text?.toString()?.trim().orEmpty(),
                    homeWalkMeters = binding.walkInput.text?.toString()?.toIntOrNull() ?: 0,
                    manualMinutes = binding.manualInput.text?.toString()?.toIntOrNull() ?: 0,
                ),
                binding.stationInput.text?.toString()?.trim().orEmpty(),
            )
        }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.profile.collect { p ->
                    profile = p
                    binding.cityText.text = p?.city?.takeIf { it.isNotBlank() } ?: "未填写"
                    binding.commuteMaxText.text =
                        "通勤上限：${p?.commuteMaxMinutes ?: 60} 分钟"
                    if (binding.addressInput.text.isNullOrBlank()) {
                        binding.addressInput.setText(p?.homeAddress.orEmpty())
                    }
                } }
                launch { vm.amapKey.collect { key ->
                    // 只在首次载入时回填，避免打字过程中被 Flow 覆盖
                    if (!keyInitialized) {
                        binding.amapKeyInput.setText(key)
                        keyInitialized = true
                    }
                } }
                launch { vm.commute.collect { c ->
                    if (binding.stationInput.text.isNullOrBlank()) {
                        binding.stationInput.setText(c.homeStation)
                    }
                    if (binding.walkInput.text.isNullOrBlank() && c.homeWalkMeters > 0) {
                        binding.walkInput.setText(c.homeWalkMeters.toString())
                    }
                    if (binding.manualInput.text.isNullOrBlank() && c.manualMinutes > 0) {
                        binding.manualInput.setText(c.manualMinutes.toString())
                    }
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }
}
