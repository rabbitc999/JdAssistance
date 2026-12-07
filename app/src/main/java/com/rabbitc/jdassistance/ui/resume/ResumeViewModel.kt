package com.rabbitc.jdassistance.ui.resume

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.resume.ResumePatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ResumeViewModel(app: Application, val jobId: Long) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)
    val resume = repo.resume

    private val _patches = MutableStateFlow<List<ResumePatch>>(emptyList())
    val patches: StateFlow<List<ResumePatch>> = _patches
    private val _selected = MutableStateFlow<Set<Int>>(emptySet())
    val selected: StateFlow<Set<Int>> = _selected
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    fun save(text: String) {
        viewModelScope.launch {
            repo.saveResume(text)
            _status.value = "已保存为新版本"
        }
    }

    fun reportStatus(value: String) {
        _status.value = value
    }

    fun toggle(index: Int) {
        _selected.value = if (index in _selected.value) _selected.value - index else _selected.value + index
    }

    fun suggest() {
        if (jobId == 0L) {
            _status.value = "从岗位详情进入才能按 JD 生成定向改写"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _status.value = null
            repo.suggestResumePatches(jobId).fold(
                onSuccess = {
                    _patches.value = it
                    _selected.value = it.indices.toSet()
                    _status.value = if (it.isEmpty()) "没有安全的改写建议；先补充简历事实" else "已生成 ${it.size} 条，逐条确认后写入"
                },
                onFailure = { _status.value = it.message ?: "生成失败" },
            )
            _busy.value = false
        }
    }

    fun apply() {
        val chosen = _patches.value.filterIndexed { index, _ -> index in _selected.value }
        if (chosen.isEmpty()) {
            _status.value = "没有勾选任何改写"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            repo.applyResumePatches(chosen).fold(
                onSuccess = {
                    _status.value = "已写入简历 v${it.version}"
                    _patches.value = emptyList()
                    _selected.value = emptySet()
                },
                onFailure = { _status.value = it.message ?: "写入失败" },
            )
            _busy.value = false
        }
    }
}
