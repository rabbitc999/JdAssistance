package com.rabbitc.jdassistance.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** 用户画像：单例行 id=1。所有时间 epoch millis。 */
@Serializable
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Long = 1,
    val city: String = "",
    val homeAddress: String = "",
    val commuteMaxMinutes: Int = 60,
    val expectedSalaryMinK: Int = 0,
    val expectedSalaryMaxK: Int = 0,
    val yearsExperience: Int = 0,
    val education: String = "",
    val targetRole: String = "",
    /** 住处最近地铁站：有它才能用离线线网算通勤。 */
    val homeStation: String = "",
    /** ScoreWeights 的 JSON；空表示默认 v1。 */
    val scoreWeightsJson: String = "",
    val onboarded: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 主简历：唯一事实源。structuredJson 存简历结构化字段，改动必须走版本。 */
@Serializable
@Entity(tableName = "master_resume")
data class MasterResumeEntity(
    @PrimaryKey val id: Long = 1,
    val version: Int = 1,
    val rawText: String = "",
    val structuredJson: String = "{}",
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 岗位：jdText 是原文，fieldsJson 是结构化字段（JdFields）。 */
@Serializable
@Entity(tableName = "job_posting")
data class JobPostingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val company: String = "",
    val title: String = "",
    val jdText: String = "",
    val fieldsJson: String = "{}",
    val source: String = "manual",
    val city: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 评分：权重带版本，改口径后旧分数可追溯。 */
@Serializable
@Entity(
    tableName = "job_score",
    foreignKeys = [ForeignKey(
        entity = JobPostingEntity::class, parentColumns = ["id"], childColumns = ["jobId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("jobId")],
)
data class JobScoreEntity(
    @PrimaryKey val jobId: Long,
    val total: Int,
    val breakdownJson: String,
    val risksJson: String,
    val explanation: String,
    val weightsVersion: String,
    val scoredAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "commute_estimate",
    foreignKeys = [ForeignKey(
        entity = JobPostingEntity::class, parentColumns = ["id"], childColumns = ["jobId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("jobId")],
)
data class CommuteEstimateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val origin: String,
    val destination: String,
    val city: String,
    val mode: String,
    val routeSummary: String,
    val minutes: Int,
    val transfers: Int,
    val walkKm: Double,
    val fare: String = "",
    val cacheKey: String,
    val cachedAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "application",
    foreignKeys = [ForeignKey(
        entity = JobPostingEntity::class, parentColumns = ["id"], childColumns = ["jobId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("jobId")],
)
data class ApplicationEntity(
    @PrimaryKey val jobId: Long,
    val appliedAt: Long = 0,
    val stage: String = "saved",
    val nextAction: String = "",
    val followUpAt: Long = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "application_event",
    foreignKeys = [ForeignKey(
        entity = JobPostingEntity::class, parentColumns = ["id"], childColumns = ["jobId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("jobId")],
)
data class ApplicationEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val fromStage: String,
    val toStage: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(
    tableName = "interview_session",
    foreignKeys = [ForeignKey(
        entity = JobPostingEntity::class, parentColumns = ["id"], childColumns = ["jobId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("jobId")],
)
data class InterviewSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val round: Int = 1,
    val questionsJson: String = "[]",
    val review: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** 会话 key 形如 "job:12:coach"；正文与结构化附件分开存。 */
@Serializable
@Entity(tableName = "ai_message", indices = [Index("sessionKey")])
data class AiMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionKey: String,
    val role: String,
    val content: String,
    val attachmentsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Key 只存 Keystore 别名与密文，明文永不落库。 */
@Serializable
@Entity(tableName = "ai_provider")
data class AiProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val baseUrl: String,
    val model: String,
    val encryptedKey: String = "",
    val capabilitiesJson: String = "{}",
    val isDefault: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 会话滚动摘要：覆盖 cutoff 之前的历史，下一轮不再重复发送这些完整轮。 */
@Serializable
@Entity(tableName = "ai_session_summary")
data class SessionSummaryEntity(
    @PrimaryKey val sessionKey: String,
    val summary: String,
    val upToMessageId: Long,
    val sourceTurns: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 本地用量账本：token 为估算值，足以发现异常增长。 */
@Serializable
@Entity(tableName = "ai_usage", indices = [Index("createdAt")])
data class AiUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scene: String,
    val model: String,
    val estimatedPromptTokens: Int,
    val estimatedCompletionTokens: Int,
    val elapsedMs: Long,
    val success: Boolean,
    val createdAt: Long = System.currentTimeMillis(),
)
