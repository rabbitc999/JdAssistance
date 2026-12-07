package com.rabbitc.jdassistance.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import com.rabbitc.jdassistance.domain.pipeline.WeeklyReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)
    val jobs = repo.jobs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val applications = repo.applications.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val todayTokens = kotlinx.coroutines.flow.flow { emit(repo.usageToday()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val weekly = MutableStateFlow<WeeklyReport?>(null)

    init {
        refreshWeekly()
    }

    /** 页面回到前台或状态变更后再读一次：周报由状态机事件驱动，不是一次性的。 */
    fun refreshWeekly() {
        viewModelScope.launch {
            weekly.value = withContext(Dispatchers.IO) { repo.weeklyReport() }
        }
    }

    fun advance(jobId: Long, event: PipelineEvent) {
        viewModelScope.launch {
            repo.advance(jobId, event)
            refreshWeekly()
        }
    }

    fun delete(jobId: Long) {
        viewModelScope.launch {
            repo.deleteJob(jobId)
            refreshWeekly()
        }
    }
}
