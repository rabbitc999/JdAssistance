package com.rabbitc.jdassistance.ui.settings

import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.jdassistance.databinding.ActivitySettingsWeightsBinding
import com.rabbitc.jdassistance.domain.score.ScoreWeights
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 评分权重：合计校验在仓库层，这里只负责把输入框读成五项数字。 */
class SettingsWeightsActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsWeightsBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }

    private var current: ScoreWeights? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsWeightsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveWeights.setOnClickListener { save() }

        listOf(binding.wCommute, binding.wSalary, binding.wMatch, binding.wGrowth, binding.wRisk)
            .forEach { edit ->
                edit.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(s: android.text.Editable?) = renderSum()
                })
            }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.weights.collect { w ->
                    current = w
                    if (binding.wCommute.text.isNullOrBlank()) fill(w)
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }

    private fun fill(w: ScoreWeights) {
        binding.weightsVersion.text = w.version
        binding.wCommute.setText(w.commute.toString())
        binding.wSalary.setText(w.salary.toString())
        binding.wMatch.setText(w.match.toString())
        binding.wGrowth.setText(w.growth.toString())
        binding.wRisk.setText(w.risk.toString())
        renderSum()
    }

    private fun read(name: android.widget.EditText, fallback: Int): Int =
        name.text?.toString()?.toIntOrNull() ?: fallback

    private fun renderSum() {
        val base = current ?: ScoreWeights()
        val sum = read(binding.wCommute, base.commute) + read(binding.wSalary, base.salary) +
            read(binding.wMatch, base.match) + read(binding.wGrowth, base.growth) +
            read(binding.wRisk, base.risk)
        binding.weightsSum.text = sum.toString()
        binding.weightsSum.setTextColor(
            if (sum == 100) {
                com.rabbitc.jdassistance.R.color.qq_success
            } else {
                com.rabbitc.jdassistance.R.color.qq_danger
            }.let { androidx.core.content.ContextCompat.getColor(this, it) },
        )
    }

    private fun save() {
        val base = current ?: ScoreWeights()
        val next = ScoreWeights(
            version = nextVersion(base.version),
            commute = read(binding.wCommute, base.commute),
            salary = read(binding.wSalary, base.salary),
            match = read(binding.wMatch, base.match),
            growth = read(binding.wGrowth, base.growth),
            risk = read(binding.wRisk, base.risk),
        )
        if (next.commute + next.salary + next.match + next.growth + next.risk != 100) {
            binding.statusBanner.isVisible = true
            binding.statusBanner.text = "五项合计必须为 100，当前不是。"
            return
        }
        vm.saveWeights(next)
    }

    private fun nextVersion(currentVersion: String): String {
        val n = currentVersion.removePrefix("v").toIntOrNull() ?: 1
        return "v${n + 1}"
    }
}
