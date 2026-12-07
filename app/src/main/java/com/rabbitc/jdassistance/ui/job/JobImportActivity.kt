package com.rabbitc.jdassistance.ui.job

import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.databinding.ActivityJobImportBinding
import com.rabbitc.jdassistance.domain.jd.JdFields
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

class JobImportActivity : BaseActivity() {
    private lateinit var binding: ActivityJobImportBinding
    private val vm: ImportViewModel by viewModels { vmFactory { ImportViewModel(application) } }

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.recognize(uri)
    }

    /** 正在把字段回填到输入框时，跳过 doAfterTextChanged，避免循环触发解析。 */
    private var filling = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJobImportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnRecognize.setOnClickListener { picker.launch("image/*") }
        binding.btnSave.setOnClickListener { vm.save() }

        binding.jdText.doAfterTextChanged {
            if (filling) return@doAfterTextChanged
            vm.onTextChange(it?.toString().orEmpty())
        }
        bindField(binding.fTitle) { copy(title = it) }
        bindField(binding.fCompany) { copy(company = it) }
        bindField(binding.fCity) { copy(city = it) }
        bindField(binding.fDistrict) { copy(district = it) }
        bindField(binding.fAddress) { copy(address = it) }
        bindField(binding.fSalaryMin) { copy(salaryMinK = it.toIntOrNull() ?: 0) }
        bindField(binding.fSalaryMax) { copy(salaryMaxK = it.toIntOrNull() ?: 0) }
        bindField(binding.fExperience) { copy(experience = it) }
        bindField(binding.fEducation) { copy(education = it) }
        bindField(binding.fSkills) { copy(skills = it.split("、", ",", "，").map { s -> s.trim() }.filter { s -> s.isNotBlank() }) }

        intent.getStringExtra("initialText")?.takeIf { it.isNotBlank() }?.let { vm.onTextChange(it) }

        observe()
    }

    private fun bindField(edit: android.widget.EditText, update: JdFields.(String) -> JdFields) {
        edit.doAfterTextChanged {
            if (filling) return@doAfterTextChanged
            vm.update(vm.fields.value.update(it?.toString().orEmpty()))
        }
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.rawText.collect { text ->
                    if (binding.jdText.text?.toString() != text) {
                        filling = true
                        binding.jdText.setText(text)
                        filling = false
                    }
                    binding.jdLength.text = "${text.length} 字"
                    binding.btnSave.isEnabled = text.isNotBlank() || vm.fields.value.jdText.isNotBlank()
                } }
                launch { vm.fields.collect { f ->
                    filling = true
                    binding.fTitle.setText(f.title)
                    binding.fCompany.setText(f.company)
                    binding.fCity.setText(f.city)
                    binding.fDistrict.setText(f.district)
                    binding.fAddress.setText(f.address)
                    binding.fSalaryMin.setText(f.salaryMinK.takeIf { it != 0 }?.toString().orEmpty())
                    binding.fSalaryMax.setText(f.salaryMaxK.takeIf { it != 0 }?.toString().orEmpty())
                    binding.fExperience.setText(f.experience)
                    binding.fEducation.setText(f.education)
                    binding.fSkills.setText(f.skills.joinToString("、"))
                    binding.needsConfirm.isVisible = f.needsConfirm.isNotEmpty()
                    binding.needsConfirm.text = "仍需确认：${f.needsConfirm.joinToString("、")}"
                    filling = false
                } }
                launch { vm.busy.collect {
                    binding.btnRecognize.isEnabled = !it
                    binding.btnRecognize.text = if (it) "识别中…" else "截图识别"
                } }
                launch { vm.error.collect {
                    binding.errorBanner.isVisible = it != null
                    binding.errorBanner.text = it.orEmpty()
                } }
                launch { vm.savedId.collect { id ->
                    binding.savedBanner.isVisible = id != null
                    if (id != null) {
                        binding.savedBanner.text = "已保存岗位 #$id，返回看板打开。"
                        Toast.makeText(this@JobImportActivity, "已保存岗位 #$id", Toast.LENGTH_SHORT).show()
                    }
                } }
            }
        }
    }
}
