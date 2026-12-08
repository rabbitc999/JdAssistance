package com.rabbitc.jdassistance.ui.job

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.data.db.JobPostingEntity
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.commute.CommuteMode
import com.rabbitc.jdassistance.domain.commute.commuteCacheKey
import com.rabbitc.jdassistance.domain.jd.JdFields
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.domain.score.ScoreItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

class JobDetailViewModel(app: Application, val jobId: Long) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)
    private val json = Json { ignoreUnknownKeys = true }

    private val _job = MutableStateFlow<JobPostingEntity?>(null)
    val job: StateFlow<JobPostingEntity?> = _job
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val score = repo.score(jobId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val commute = repo.commute(jobId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _stage = MutableStateFlow(Stage.SAVED)
    val stage: StateFlow<Stage> = _stage
    private val _answer = MutableStateFlow("")
    val answer: StateFlow<String> = _answer
    private val _toolNote = MutableStateFlow("")
    val toolNote: StateFlow<String> = _toolNote
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice
    private val _lastQuestion = MutableStateFlow("")
    val lastQuestion: StateFlow<String> = _lastQuestion

    init {
        reloadStage()
    }

    /** 从面试页/简历页返回时重新读阶段，让岗位卡片和待办保持同步。 */
    fun reloadStage() {
        viewModelScope.launch {
            _job.value = repo.getJob(jobId)
            repo.applications.first().firstOrNull { it.jobId == jobId }?.let {
                _stage.value = Stage.from(it.stage)
            }
        }
    }

    fun rescore(minutes: Int?) {
        viewModelScope.launch {
            if (minutes != null) {
                repo.setCommute(jobId, "", "", CommuteMode.MANUAL.name, minutes, 0, 0.0,
                    "手填单程 $minutes 分钟", commuteCacheKey("", "", CommuteMode.MANUAL, "manual"))
            }
            repo.scoreJob(jobId)
        }
    }

    fun estimateCommute(origin: String, destination: String) {
        viewModelScope.launch {
            _busy.value = true
            val profile = repo.profile.first()
            val fields = JdFields.from(_job.value?.fieldsJson.orEmpty())
            val result = repo.estimateCommute(
                jobId,
                origin.ifBlank { profile?.homeStation?.ifBlank { profile.homeAddress }.orEmpty() },
                destination.ifBlank { fields.address.ifBlank { fields.district } },
                fields.city.ifBlank { profile?.city.orEmpty() },
            )
            result.fold(
                onSuccess = {
                    _notice.value = it.note.takeIf { n -> n.isNotBlank() }
                    repo.scoreJob(jobId)
                },
                onFailure = { _error.value = it.message ?: "通勤计算失败" },
            )
            _busy.value = false
        }
    }

    fun askCoach(question: String, buddy: Boolean) {
        if (question.isBlank()) return
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            _notice.value = null
            _lastQuestion.value = question
            val scene = if (buddy) Scene.BUDDY else Scene.COACH
            val key = if (buddy) "job:$jobId:buddy" else "job:$jobId:coach"
            repo.ask(scene, key, question, jobId = jobId).fold(
                onSuccess = {
                    _answer.value = it.reply.text
                    _toolNote.value = it.toolResult?.let { r -> "工具 ${r.name}：${r.summary}" }.orEmpty()
                    val notes = mutableListOf<String>()
                    if (it.droppedTurns > 0) notes += "为控制成本，省略了 ${it.droppedTurns} 轮早期历史"
                    if (it.pressureRatio > 0) notes += "上下文占用约 ${(it.pressureRatio * 100).toInt()}%"
                    _notice.value = notes.joinToString("；").ifBlank { null }
                },
                onFailure = { _error.value = it.message ?: "请求失败" },
            )
            _busy.value = false
        }
    }

    /** 清空当前模式的对话：消息与摘要一起删，只清教练或搭子其中一个会话。 */
    fun clearChat(buddy: Boolean) {
        viewModelScope.launch {
            val key = if (buddy) "job:$jobId:buddy" else "job:$jobId:coach"
            runCatching { repo.clearSession(key) }
                .onSuccess {
                    _lastQuestion.value = ""
                    _answer.value = ""
                    _toolNote.value = ""
                    _notice.value = null
                    _error.value = null
                }
                .onFailure { _error.value = it.message ?: "清空对话失败" }
        }
    }

    fun advance(event: PipelineEvent) {
        viewModelScope.launch {
            if (repo.advance(jobId, event)) {
                _stage.value = Stage.from(repo.applications.first().firstOrNull { it.jobId == jobId }?.stage.orEmpty())
            } else {
                _error.value = "当前阶段不允许这个操作"
            }
        }
    }

    fun breakDown(value: String): List<ScoreItem> =
        runCatching { json.decodeFromString<List<ScoreItem>>(value) }.getOrDefault(emptyList())

    fun risks(value: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())
}
