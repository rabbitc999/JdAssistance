package com.rabbitc.jdassistance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 岗位会话 key 前缀。必须带结尾冒号：sessionKey 形如 "job:12:coach"，
 * 只写 "job:1%" 会在删 job 1 时把 job 12 的聊天一起删掉。
 */
fun jobSessionPrefix(jobId: Long): String = "job:$jobId:%"

@Dao
interface ProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun flow(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun get(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(profile: UserProfileEntity)
}

@Dao
interface ResumeDao {
    @Query("SELECT * FROM master_resume WHERE id = 1")
    fun flow(): Flow<MasterResumeEntity?>

    @Query("SELECT * FROM master_resume WHERE id = 1")
    suspend fun get(): MasterResumeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(resume: MasterResumeEntity)
}

@Dao
interface JobDao {
    @Query("SELECT * FROM job_posting ORDER BY updatedAt DESC")
    fun flowAll(): Flow<List<JobPostingEntity>>

    @Query("SELECT * FROM job_posting WHERE id = :id")
    suspend fun get(id: Long): JobPostingEntity?

    @Insert
    suspend fun insert(job: JobPostingEntity): Long

    @Query("UPDATE job_posting SET jdText = :text, fieldsJson = :fields, city = :city, updatedAt = :now WHERE id = :id")
    suspend fun updateContent(id: Long, text: String, fields: String, city: String, now: Long)

    @Query("DELETE FROM job_posting WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM job_posting ORDER BY id")
    suspend fun all(): List<JobPostingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<JobPostingEntity>)

    @Query("DELETE FROM job_posting")
    suspend fun clear()
}

@Dao
interface ScoreDao {
    @Query("SELECT * FROM job_score WHERE jobId = :jobId")
    fun flow(jobId: Long): Flow<JobScoreEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(score: JobScoreEntity)

    @Query("SELECT * FROM job_score ORDER BY jobId")
    suspend fun all(): List<JobScoreEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<JobScoreEntity>)

    @Query("DELETE FROM job_score")
    suspend fun clear()
}

@Dao
interface CommuteDao {
    @Query("SELECT * FROM commute_estimate WHERE jobId = :jobId AND cacheKey = :cacheKey ORDER BY cachedAt DESC LIMIT 1")
    suspend fun find(jobId: Long, cacheKey: String): CommuteEstimateEntity?

    @Insert
    suspend fun insert(estimate: CommuteEstimateEntity)

    @Query("SELECT * FROM commute_estimate WHERE jobId = :jobId ORDER BY cachedAt DESC LIMIT 1")
    fun flowForJob(jobId: Long): Flow<CommuteEstimateEntity?>

    @Query("SELECT * FROM commute_estimate WHERE jobId = :jobId ORDER BY cachedAt DESC LIMIT 1")
    suspend fun latest(jobId: Long): CommuteEstimateEntity?

    @Query("SELECT * FROM commute_estimate ORDER BY id")
    suspend fun all(): List<CommuteEstimateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CommuteEstimateEntity>)

    @Query("DELETE FROM commute_estimate")
    suspend fun clear()
}

@Dao
interface ApplicationDao {
    @Query("SELECT * FROM application ORDER BY updatedAt DESC")
    fun flowAll(): Flow<List<ApplicationEntity>>

    @Query("SELECT * FROM application WHERE jobId = :jobId")
    fun flow(jobId: Long): Flow<ApplicationEntity?>

    @Query("SELECT * FROM application WHERE jobId = :jobId")
    suspend fun get(jobId: Long): ApplicationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(app: ApplicationEntity)

    @Query("UPDATE application SET stage = :stage, nextAction = :next, followUpAt = :followUp, updatedAt = :now WHERE jobId = :jobId")
    suspend fun updateStage(jobId: Long, stage: String, next: String, followUp: Long, now: Long)

    @Insert
    suspend fun insertEvent(event: ApplicationEventEntity)

    @Query("SELECT * FROM application_event WHERE jobId = :jobId ORDER BY createdAt ASC")
    fun events(jobId: Long): Flow<List<ApplicationEventEntity>>

    @Query("SELECT * FROM application ORDER BY jobId")
    suspend fun all(): List<ApplicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ApplicationEntity>)

    @Query("SELECT * FROM application_event ORDER BY id")
    suspend fun allEvents(): List<ApplicationEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(items: List<ApplicationEventEntity>)

    @Query("DELETE FROM application")
    suspend fun clear()

    @Query("DELETE FROM application_event")
    suspend fun clearEvents()
}

@Dao
interface InterviewDao {
    @Query("SELECT * FROM interview_session WHERE jobId = :jobId ORDER BY createdAt DESC")
    fun flowForJob(jobId: Long): Flow<List<InterviewSessionEntity>>

    @Insert
    suspend fun insert(session: InterviewSessionEntity)

    @Update
    suspend fun update(session: InterviewSessionEntity)

    @Query("SELECT * FROM interview_session ORDER BY id")
    suspend fun all(): List<InterviewSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<InterviewSessionEntity>)

    @Query("DELETE FROM interview_session WHERE jobId = :jobId")
    suspend fun deleteForJob(jobId: Long)

    @Query("DELETE FROM interview_session")
    suspend fun clear()
}

/** 聊天 DAO 只提供按会话取最近 N 条：上下文组装永远从 DB 读，不信任 UI 缓存。 */
@Dao
interface MessageDao {
    @Query("SELECT * FROM ai_message WHERE sessionKey = :key ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun latest(key: String, limit: Int): List<AiMessageEntity>

    @Query("SELECT * FROM ai_message WHERE sessionKey = :key ORDER BY createdAt ASC, id ASC")
    fun flow(key: String): Flow<List<AiMessageEntity>>

    @Insert
    suspend fun insert(message: AiMessageEntity): Long

    @Query("DELETE FROM ai_message WHERE sessionKey = :key")
    suspend fun clear(key: String)

    /**
     * 按岗位删除聊天：sessionKey 形如 "job:12:coach"。
     * LIKE 前缀匹配必须用 'job:12:%'（带结尾冒号），否则 job:1 会误删 job:12 的会话。
     */
    @Query("DELETE FROM ai_message WHERE sessionKey LIKE :prefix")
    suspend fun deleteByJobPrefix(prefix: String)

    @Query("SELECT * FROM ai_message ORDER BY id")
    suspend fun all(): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<AiMessageEntity>)

    @Query("DELETE FROM ai_message")
    suspend fun clearAll()
}

@Dao
interface SessionSummaryDao {
    @Query("SELECT * FROM ai_session_summary WHERE sessionKey = :key")
    suspend fun get(key: String): SessionSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(summary: SessionSummaryEntity)

    @Query("DELETE FROM ai_session_summary WHERE sessionKey = :key")
    suspend fun delete(key: String)

    /** 与 MessageDao 同口径：前缀带结尾冒号，避免删掉 id 互为前缀的岗位。 */
    @Query("DELETE FROM ai_session_summary WHERE sessionKey LIKE :prefix")
    suspend fun deleteByJobPrefix(prefix: String)

    @Query("SELECT * FROM ai_session_summary ORDER BY sessionKey")
    suspend fun all(): List<SessionSummaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SessionSummaryEntity>)

    @Query("DELETE FROM ai_session_summary")
    suspend fun clear()
}

@Dao
interface ProviderDao {
    @Query("SELECT * FROM ai_provider ORDER BY id DESC")
    fun flowAll(): Flow<List<AiProviderEntity>>

    @Query("SELECT * FROM ai_provider WHERE id = :id")
    suspend fun get(id: Long): AiProviderEntity?

    @Query("SELECT * FROM ai_provider WHERE isDefault = 1 ORDER BY id DESC LIMIT 1")
    suspend fun getDefault(): AiProviderEntity?

    @Insert
    suspend fun insert(provider: AiProviderEntity): Long

    @Query("UPDATE ai_provider SET isDefault = 0")
    suspend fun clearDefault()

    @Query("UPDATE ai_provider SET isDefault = 1 WHERE id = :id")
    suspend fun setDefault(id: Long)

    @Query("UPDATE ai_provider SET baseUrl = :baseUrl, model = :model, encryptedKey = :key, capabilitiesJson = :caps, updatedAt = :now WHERE id = :id")
    suspend fun update(id: Long, baseUrl: String, model: String, key: String, caps: String, now: Long)

    @Query("DELETE FROM ai_provider WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(usage: AiUsageEntity)

    @Query("SELECT * FROM ai_usage ORDER BY createdAt DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<AiUsageEntity>

    @Query("SELECT SUM(estimatedPromptTokens) FROM ai_usage WHERE createdAt >= :from")
    suspend fun promptTokensSince(from: Long): Long?
}
