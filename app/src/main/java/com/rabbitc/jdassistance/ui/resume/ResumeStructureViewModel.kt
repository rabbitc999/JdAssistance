package com.rabbitc.jdassistance.ui.resume

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.resume.ResumeImport
import com.rabbitc.jdassistance.domain.resume.ResumeRenderer
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 结构页只管事实库：渲染出的 md 是底稿，写入前用户仍可在主稿页改。 */
class ResumeStructureViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)

    private val _structure = MutableStateFlow(ResumeStructure.EMPTY)
    val structure: StateFlow<ResumeStructure> = _structure
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status
    /** 导入成功后通知页面重新填充表单，避免旧输入框内容覆盖刚导入的事实。 */
    private val _reloadToken = MutableStateFlow(0)
    val reloadToken: StateFlow<Int> = _reloadToken
    /** 只有从 Room 读到真实数据后才允许页面首次填充，避免被 EMPTY 占位值锁死。 */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    init {
        // 持续观察事实库：从条目 / 分区编辑页返回后列表要立即刷新。
        viewModelScope.launch {
            repo.resume.collect { entity ->
                entity?.let { _structure.value = ResumeStructure.from(it.structuredJson) }
                _loaded.value = true
            }
        }
    }

    fun update(value: ResumeStructure) {
        _structure.value = value
    }

    fun saveStructure(value: ResumeStructure) {
        viewModelScope.launch {
            runCatching { repo.saveResumeStructure(value) }
                .onSuccess {
                    _structure.value = value
                    _status.value = "结构已保存"
                }
                .onFailure { _status.value = it.message ?: "保存失败" }
        }
    }

    fun generateDraft(value: ResumeStructure) {
        viewModelScope.launch {
            runCatching { repo.saveResumeDraft(ResumeRenderer.render(value), value) }
                .onSuccess {
                    _structure.value = value
                    _status.value = "已按结构生成主稿"
                }
                .onFailure { _status.value = it.message ?: "生成失败" }
        }
    }

    fun importStructure(text: String?) {
        val parsed = ResumeImport.parse(text)
        if (parsed == null) {
            _status.value = "不是有效的简历结构 JSON"
            return
        }
        viewModelScope.launch {
            runCatching { repo.saveResumeStructure(parsed) }
                .onSuccess {
                    _structure.value = parsed
                    _status.value = "已导入简历结构"
                    _reloadToken.value++
                }
                .onFailure { _status.value = it.message ?: "导入失败" }
        }
    }
}
