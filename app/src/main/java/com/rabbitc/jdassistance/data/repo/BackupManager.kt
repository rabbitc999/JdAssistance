package com.rabbitc.jdassistance.data.repo

import com.rabbitc.jdassistance.data.db.AppDatabase
import com.rabbitc.jdassistance.data.db.ApplicationEntity
import com.rabbitc.jdassistance.data.db.ApplicationEventEntity
import com.rabbitc.jdassistance.data.db.AiMessageEntity
import com.rabbitc.jdassistance.data.db.CommuteEstimateEntity
import com.rabbitc.jdassistance.data.db.InterviewSessionEntity
import com.rabbitc.jdassistance.data.db.JobPostingEntity
import com.rabbitc.jdassistance.data.db.JobScoreEntity
import com.rabbitc.jdassistance.data.db.MasterResumeEntity
import com.rabbitc.jdassistance.data.db.SessionSummaryEntity
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 本地 JSON 备份：防止用户被锁死。
 * 刻意不包含 ai_provider：API Key 永不进入导出文件，导入后需重新配置 AI 服务。
 */
@Serializable
data class BackupPayload(
    val format: String = "jdassistance-backup",
    val version: Int = 2,
    val exportedAt: Long = 0L,
    val profile: UserProfileEntity? = null,
    val resume: MasterResumeEntity? = null,
    val jobs: List<JobPostingEntity> = emptyList(),
    val scores: List<JobScoreEntity> = emptyList(),
    val commutes: List<CommuteEstimateEntity> = emptyList(),
    val applications: List<ApplicationEntity> = emptyList(),
    val events: List<ApplicationEventEntity> = emptyList(),
    val interviews: List<InterviewSessionEntity> = emptyList(),
    val messages: List<AiMessageEntity> = emptyList(),
    val summaries: List<SessionSummaryEntity> = emptyList(),
)

class BackupManager(private val db: AppDatabase) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun export(): String = json.encodeToString(BackupPayload(
        exportedAt = System.currentTimeMillis(),
        profile = db.profileDao().get(),
        resume = db.resumeDao().get(),
        jobs = db.jobDao().all(),
        scores = db.scoreDao().all(),
        commutes = db.commuteDao().all(),
        applications = db.applicationDao().all(),
        events = db.applicationDao().allEvents(),
        interviews = db.interviewDao().all(),
        messages = db.messageDao().all(),
        summaries = db.summaryDao().all(),
    ))

    suspend fun import(text: String) {
        val payload = json.decodeFromString<BackupPayload>(text)
        require(payload.format == "jdassistance-backup") { "不是求职陪跑备份文件" }
        require(payload.version == 2) { "备份版本不支持：${payload.version}" }

        db.messageDao().clearAll()
        db.summaryDao().clear()
        db.interviewDao().clear()
        db.applicationDao().clearEvents()
        db.applicationDao().clear()
        db.commuteDao().clear()
        db.scoreDao().clear()
        db.jobDao().clear()

        payload.profile?.let { db.profileDao().save(it.copy(id = 1)) }
        payload.resume?.let { db.resumeDao().save(it.copy(id = 1)) }
        if (payload.jobs.isNotEmpty()) db.jobDao().insertAll(payload.jobs)
        if (payload.scores.isNotEmpty()) db.scoreDao().insertAll(payload.scores)
        if (payload.commutes.isNotEmpty()) db.commuteDao().insertAll(payload.commutes)
        if (payload.applications.isNotEmpty()) db.applicationDao().insertAll(payload.applications)
        if (payload.events.isNotEmpty()) db.applicationDao().insertEvents(payload.events)
        if (payload.interviews.isNotEmpty()) db.interviewDao().insertAll(payload.interviews)
        if (payload.messages.isNotEmpty()) db.messageDao().insertAll(payload.messages)
        if (payload.summaries.isNotEmpty()) db.summaryDao().insertAll(payload.summaries)
    }
}
