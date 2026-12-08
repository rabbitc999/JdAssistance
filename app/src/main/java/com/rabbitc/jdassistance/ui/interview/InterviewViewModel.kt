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
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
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
    /** 当前这一场的数据库 id：0 表示还没落库，退出页面后靠它恢复题目。 */
    private var sessionId = 0L

    init {
        viewModelScope.launch {
            // 退出再进来要接着上一场：Room 是唯一事实源，不信任 UI 缓存。
            val last = repo.interviews(jobId).first().firstOrNull() ?: return@launch
            val saved = InterviewStore.decode(last.questionsJson)
            if (saved.isNotEmpty()) {
                _turns.value = saved
                _review.value = last.review
                sessionId = last.id
            }
        }
    }

    private suspend fun persist(review: String = _review.value) {
        val turns = _turns.value
        if (turns.isEmpty()) return
        val entity = InterviewSessionEntity(
            id = sessionId,
            jobId = jobId,
            questionsJson = InterviewStore.encode(turns),
            review = review,
        )
        if (sessionId == 0L) {
            repo.saveInterview(entity)
            sessionId = repo.interviews(jobId).first().firstOrNull()?.id ?: 0L
        } else {
            repo.updateInterview(entity.copy(id = sessionId))
        }
    }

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
                    if (question.isNotBlank()) {
                        // 新一轮：清掉上一轮的题和复盘，聊天历史留着给 AI 当上下文。
                        _turns.value = listOf(InterviewTurn(question, hint = q?.goodAnswerHint.orEmpty()))
                        _review.value = ""
                        sessionId = 0L
                        persist()
                        markInterviewStage()
                    } else _error.value = "没有拿到题目，请重试"
                },
                onFailure = { _error.value = it.message ?: "出题失败" },
            )
            _busy.value = false
        }
    }

    /** 首次出题即推进岗位到面试阶段，首页统计和待办由状态机事件驱动刷新。 */
    private suspend fun markInterviewStage() {
        repo.advance(jobId, PipelineEvent.INTERVIEW, "模拟面试已开始")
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
                    persist()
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
                    persist(it.reply.text)
                },
                onFailure = { _error.value = it.message ?: "复盘失败，回答已保留在本地" },
            )
            _busy.value = false
        }
    }

    /** 清空面试记录与对应的对话/复盘会话；清空后回到「可以重新出题」的初始态。 */
    fun clearHistory() {
        viewModelScope.launch {
            _busy.value = true
            runCatching { repo.clearInterviewHistory(jobId) }
                .onSuccess {
                    _turns.value = emptyList()
                    _review.value = ""
                    _error.value = null
                    sessionId = 0L
                }
                .onFailure { _error.value = it.message ?: "清空失败" }
            _busy.value = false
        }
    }
}
