package com.rabbitc.jdassistance.ui.job

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.jd.JdFields
import com.rabbitc.jdassistance.domain.jd.JdParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ImportViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)

    private val _fields = MutableStateFlow(JdFields())
    val fields: StateFlow<JdFields> = _fields
    private val _rawText = MutableStateFlow("")
    val rawText: StateFlow<String> = _rawText
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _savedId = MutableStateFlow<Long?>(null)
    val savedId: StateFlow<Long?> = _savedId

    fun onTextChange(text: String) {
        _rawText.value = text
        _fields.value = JdParser.parse(text)
        _savedId.value = null
    }

    fun update(fields: JdFields) {
        _fields.value = fields
    }

    fun recognize(uri: Uri) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            val dataUrl = JdImageCodec.dataUrl(context, uri)
            if (dataUrl == null) {
                _error.value = "图片读取失败，请换一张"
                _busy.value = false
                return@launch
            }
            repo.extractJdFromImage(dataUrl).fold(
                onSuccess = {
                    _fields.value = it
                    _rawText.value = it.jdText
                    _savedId.value = null
                },
                onFailure = { _error.value = it.message ?: "识别失败" },
            )
            _busy.value = false
        }
    }

    fun save() {
        viewModelScope.launch {
            val text = _rawText.value.ifBlank { _fields.value.jdText }
            if (text.isBlank()) {
                _error.value = "JD 正文为空"
                return@launch
            }
            _savedId.value = repo.importJob(text, _fields.value.copy(jdText = text), source = "image_or_paste")
        }
    }
}
