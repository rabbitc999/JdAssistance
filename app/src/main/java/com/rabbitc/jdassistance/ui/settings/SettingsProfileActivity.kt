package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import com.rabbitc.jdassistance.databinding.ActivitySettingsProfileBinding
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 我的信息：只把输入框内容组装成 UserProfileEntity 保存，界面全在 XML。 */
class SettingsProfileActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsProfileBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    private var current: UserProfileEntity? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.profile.collect { p ->
                    current = p
                    if (binding.fCity.text.isNullOrBlank() && binding.fTargetRole.text.isNullOrBlank()) {
                        fill(p)
                    }
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }

    private fun fill(p: UserProfileEntity?) {
        if (p == null) return
        binding.fCity.setText(p.city)
        binding.fHomeAddress.setText(p.homeAddress)
        binding.fHomeStation.setText(p.homeStation)
        binding.fCommuteMax.setText(p.commuteMaxMinutes.toString())
        binding.fTargetRole.setText(p.targetRole)
        binding.fYears.setText(p.yearsExperience.takeIf { it > 0 }?.toString().orEmpty())
        binding.fEducation.setText(p.education)
        binding.fSalaryMin.setText(p.expectedSalaryMinK.takeIf { it > 0 }?.toString().orEmpty())
        binding.fSalaryMax.setText(p.expectedSalaryMaxK.takeIf { it > 0 }?.toString().orEmpty())
    }

    private fun save() {
        val base = current ?: UserProfileEntity()
        val city = binding.fCity.text?.toString()?.trim().orEmpty()
        val station = binding.fHomeStation.text?.toString()?.trim().orEmpty()
        val next = base.copy(
            city = city,
            homeAddress = binding.fHomeAddress.text?.toString()?.trim().orEmpty(),
            homeStation = station,
            commuteMaxMinutes = binding.fCommuteMax.text?.toString()?.toIntOrNull() ?: base.commuteMaxMinutes,
            targetRole = binding.fTargetRole.text?.toString()?.trim().orEmpty(),
            yearsExperience = binding.fYears.text?.toString()?.toIntOrNull() ?: 0,
            education = binding.fEducation.text?.toString()?.trim().orEmpty(),
            expectedSalaryMinK = binding.fSalaryMin.text?.toString()?.toIntOrNull() ?: 0,
            expectedSalaryMaxK = binding.fSalaryMax.text?.toString()?.toIntOrNull() ?: 0,
            onboarded = base.onboarded || (city.isNotBlank() && station.isNotBlank()),
        )
        vm.saveProfile(next)
        binding.statusBanner.isVisible = true
        binding.statusBanner.text = "已保存"
    }
}
