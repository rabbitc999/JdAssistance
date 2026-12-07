package com.rabbitc.jdassistance.ui.interview

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.ai.prompt.Prompts
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.data.db.InterviewSessionEntity
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.interview.InterviewStore
import com.rabbitc.jdassistance.domain.interview.InterviewTurn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class InterviewViewModel(app: Application, val jobId: Long) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)
    val sessions = repo.interviews(jobId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _turns = MutableStateFlow<List<InterviewTurn>>(emptyList())
    val turns: StateFlow<List<InterviewTurn>> = _turns
    private val _review = MutableStateFlow("")
    val review: StateFlow<String> = _review
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val sessionKey = "job:$jobId:interviewer"

    fun start() {
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            repo.ask(Scene.INTERVIEWER, sessionKey,
                Prompts.interviewStart(),
                jobId = jobId, allowTools = false).fold(
                onSuccess = {
                    val q = it.reply.questions.firstOrNull()
                    val question = q?.q?.ifBlank { null } ?: it.reply.text
                    if (question.isNotBlank()) _turns.value = listOf(InterviewTurn(question, hint = q?.goodAnswerHint.orEmpty()))
                    else _error.value = "没有拿到题目，请重试"
                },
                onFailure = { _error.value = it.message ?: "出题失败" },
            )
            _busy.value = false
        }
    }

    fun submit(answer: String) {
        if (answer.isBlank() || _turns.value.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            repo.ask(Scene.INTERVIEWER, sessionKey,
                Prompts.interviewNext(answer),
                jobId = jobId, allowTools = false).fold(
                onSuccess = {
                    val last = _turns.value.last().copy(answer = answer)
                    val next = it.reply.questions.firstOrNull()
                    val question = next?.q?.ifBlank { null } ?: it.reply.text
                    _turns.value = if (question.isNotBlank()) {
                        _turns.value.dropLast(1) + last + InterviewTurn(question, hint = next?.goodAnswerHint.orEmpty())
                    } else _turns.value.dropLast(1) + last
                },
                onFailure = { _error.value = it.message ?: "追问失败" },
            )
            _busy.value = false
        }
    }

    fun finish() {
        if (_turns.value.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val transcript = _turns.value.joinToString("\n") { "问：${it.question}\n答：${it.answer}" }
            repo.ask(Scene.BACKGROUND, "job:$jobId:review",
                Prompts.interviewReview(transcript),
                jobId = jobId, background = true, allowTools = false).fold(
                onSuccess = {
                    _review.value = it.reply.text
                    repo.saveInterview(InterviewSessionEntity(
                        jobId = jobId, questionsJson = InterviewStore.encode(_turns.value), review = _review.value,
                    ))
                },
                onFailure = { _error.value = it.message ?: "复盘失败，回答已保留在本地" },
            )
            _busy.value = false
        }
    }
}
