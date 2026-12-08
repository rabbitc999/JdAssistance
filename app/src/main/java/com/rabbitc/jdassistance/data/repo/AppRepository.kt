package com.rabbitc.jdassistance.data.repo

import android.content.Context
import androidx.room.withTransaction
import com.rabbitc.jdassistance.ai.context.ConversationSummary
import com.rabbitc.jdassistance.ai.context.JobContext
import com.rabbitc.jdassistance.ai.context.ProfileContext
import com.rabbitc.jdassistance.ai.context.ResumeSnippet
import com.rabbitc.jdassistance.ai.context.SceneBudget
import com.rabbitc.jdassistance.ai.context.SceneContext
import com.rabbitc.jdassistance.ai.context.StoredMessage
import com.rabbitc.jdassistance.ai.context.TokenEstimator
import com.rabbitc.jdassistance.ai.prompt.Prompts
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.ai.provider.AiException
import com.rabbitc.jdassistance.ai.provider.KeyVault
import com.rabbitc.jdassistance.ai.provider.OpenAiClient
import com.rabbitc.jdassistance.ai.reply.ChatReply
import com.rabbitc.jdassistance.ai.reply.JsonReply
import com.rabbitc.jdassistance.ai.tools.ToolCallReply
import com.rabbitc.jdassistance.ai.tools.ToolRegistry
import com.rabbitc.jdassistance.ai.tools.ToolResult
import com.rabbitc.jdassistance.data.db.AiMessageEntity
import com.rabbitc.jdassistance.data.db.AiProviderEntity
import com.rabbitc.jdassistance.data.db.AiUsageEntity
import com.rabbitc.jdassistance.data.db.AppDatabase
import com.rabbitc.jdassistance.data.db.ApplicationEntity
import com.rabbitc.jdassistance.data.db.ApplicationEventEntity
import com.rabbitc.jdassistance.data.db.InterviewSessionEntity
import com.rabbitc.jdassistance.data.db.JobPostingEntity
import com.rabbitc.jdassistance.data.db.JobScoreEntity
import com.rabbitc.jdassistance.data.db.jobSessionPrefix
import com.rabbitc.jdassistance.data.db.MasterResumeEntity
import com.rabbitc.jdassistance.data.db.SessionSummaryEntity
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import com.rabbitc.jdassistance.domain.commute.CommuteResult
import com.rabbitc.jdassistance.domain.commute.MetroPlaces
import com.rabbitc.jdassistance.domain.commute.commuteCacheKey
import com.rabbitc.jdassistance.domain.commute.degrade
import com.rabbitc.jdassistance.domain.commute.estimateMetro
import com.rabbitc.jdassistance.domain.jd.JdFields
import com.rabbitc.jdassistance.domain.jd.JdParser
import com.rabbitc.jdassistance.domain.pipeline.ApplicationStateMachine
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.domain.resume.ResumeFactLock
import com.rabbitc.jdassistance.domain.resume.ResumePatch
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import com.rabbitc.jdassistance.domain.resume.ResumeTailor
import com.rabbitc.jdassistance.domain.score.JobScorer
import com.rabbitc.jdassistance.domain.score.ScoreInput
import com.rabbitc.jdassistance.domain.score.ScoreResult
import com.rabbitc.jdassistance.domain.score.ScoreWeights
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** 用例层：UI 不直接调 provider、不直接拼 prompt。 */
class AppRepository(context: Context) {
    private val db = AppDatabase.get(context)
    private val vault = KeyVault(context)
    private val ai = OpenAiClient()
    private val metro = MetroDataSource(context)
    private val backup = BackupManager(db)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val compacting = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    val profile: Flow<UserProfileEntity?> = db.profileDao().flow()
    val resume: Flow<MasterResumeEntity?> = db.resumeDao().flow()
    val jobs: Flow<List<JobPostingEntity>> = db.jobDao().flowAll()
    val applications: Flow<List<ApplicationEntity>> = db.applicationDao().flowAll()
    val providers: Flow<List<AiProviderEntity>> = db.providerDao().flowAll()

    suspend fun saveProfile(profile: UserProfileEntity) = db.profileDao().save(profile.copy(updatedAt = now()))

    suspend fun saveResume(rawText: String): MasterResumeEntity {
        val current = db.resumeDao().get()
        val next = MasterResumeEntity(
            version = (current?.version ?: 0) + 1, rawText = rawText,
            structuredJson = current?.structuredJson ?: "{}",
        )
        db.resumeDao().save(next)
        return next
    }

    /** 只更新结构化事实库，主稿原文不动；改事实也会升版本，便于追溯。 */
    suspend fun saveResumeStructure(structure: ResumeStructure): MasterResumeEntity {
        val current = db.resumeDao().get() ?: MasterResumeEntity()
        val next = current.copy(
            version = current.version + 1,
            structuredJson = ResumeStructure.toJson(structure),
            updatedAt = now(),
        )
        db.resumeDao().save(next)
        return next
    }

    /** 主稿与事实库一起写入（从结构生成主稿时用），只升一个版本。 */
    suspend fun saveResumeDraft(rawText: String, structure: ResumeStructure): MasterResumeEntity {
        val current = db.resumeDao().get() ?: MasterResumeEntity()
        val next = current.copy(
            version = current.version + 1,
            rawText = rawText,
            structuredJson = ResumeStructure.toJson(structure),
            updatedAt = now(),
        )
        db.resumeDao().save(next)
        return next
    }

    suspend fun weights(): ScoreWeights {
        val raw = db.profileDao().get()?.scoreWeightsJson.orEmpty()
        if (raw.isBlank()) return ScoreWeights()
        return JsonReply.parseObject<ScoreWeights>(raw)?.takeIf { it.version.isNotBlank() } ?: ScoreWeights()
    }

    suspend fun saveWeights(weights: ScoreWeights) {
        require(weights.commute + weights.salary + weights.match + weights.growth + weights.risk == 100) {
            "权重之和必须为 100"
        }
        val p = db.profileDao().get() ?: UserProfileEntity()
        db.profileDao().save(p.copy(scoreWeightsJson = json.encodeToString(weights), updatedAt = now()))
    }

    suspend fun importJob(text: String, fields: JdFields, source: String = "manual"): Long {
        val job = JobPostingEntity(
            company = fields.company, title = fields.title, jdText = text,
            fieldsJson = JdFields.toJson(fields.copy(jdText = text)),
            source = source, city = fields.city,
        )
        val id = db.jobDao().insert(job)
        db.applicationDao().save(ApplicationEntity(jobId = id, stage = Stage.SAVED.name))
        return id
    }

    suspend fun getJob(id: Long): JobPostingEntity? = db.jobDao().get(id)

    suspend fun updateJobFields(jobId: Long, fields: JdFields) {
        val job = db.jobDao().get(jobId) ?: return
        db.jobDao().updateContent(jobId, job.jdText, JdFields.toJson(fields), fields.city, now())
    }

    fun score(jobId: Long): Flow<JobScoreEntity?> = db.scoreDao().flow(jobId)

    suspend fun scoreJob(jobId: Long): ScoreResult? {
        val job = db.jobDao().get(jobId) ?: return null
        val fields = JdFields.from(job.fieldsJson)
        val profile = db.profileDao().get() ?: UserProfileEntity()
        val commute = db.commuteDao().latest(jobId)
        val result = JobScorer.score(
            ScoreInput(
                fields = fields,
                commuteMinutes = commute?.minutes,
                commuteMaxMinutes = profile.commuteMaxMinutes,
                expectedMinK = profile.expectedSalaryMinK,
                expectedMaxK = profile.expectedSalaryMaxK,
                yearsExperience = profile.yearsExperience,
                skills = profile.targetRole.split("、", ",", "，").map { it.trim() }.filter { it.isNotBlank() },
            ),
            weights(),
        )
        saveScore(jobId, result)
        return result
    }

    suspend fun saveScore(jobId: Long, result: ScoreResult) {
        db.scoreDao().save(JobScoreEntity(
            jobId = jobId, total = result.total, weightsVersion = result.weightsVersion,
            breakdownJson = json.encodeToString(result.items),
            risksJson = json.encodeToString(result.risks), explanation = result.explanation,
        ))
    }

    suspend fun advance(jobId: Long, event: PipelineEvent, note: String = ""): Boolean {
        val app = db.applicationDao().get(jobId) ?: return false
        val current = Stage.from(app.stage)
        val next = ApplicationStateMachine.next(current, event) ?: return false
        db.applicationDao().updateStage(
            jobId, next.name, ApplicationStateMachine.nextAction(next),
            if (next == Stage.APPLIED) now() + 5L * 24 * 3600 * 1000 else 0,
            now(),
        )
        db.applicationDao().insertEvent(ApplicationEventEntity(
            jobId = jobId, fromStage = current.name, toStage = next.name, note = note, createdAt = now(),
        ))
        return true
    }

    /** 真实线网通勤；没有数据/落点失败时显式降级，绝不编造分钟数。 */
    suspend fun estimateCommute(
        jobId: Long, origin: String, destination: String, city: String,
    ): Result<CommuteResult> = runCatching {
        val fields = JdFields.from(db.jobDao().get(jobId)?.fieldsJson.orEmpty())
        val targetCity = city.ifBlank { fields.city }
        // 用户手填起点优先；为空时用设置的家。AI 工具不能把 JD 地址塞进 origin。
        val profile = db.profileDao().get()
        val home = origin.takeIf { it.isNotBlank() }
            ?: profile?.homeStation?.takeIf { it.isNotBlank() }
            ?: profile?.homeAddress.orEmpty()
        val network = metro.find(targetCity) ?: return@runCatching degrade(home, destination, false)
        val from = MetroPlaces.matchStation(network, home)
            ?: return@runCatching degrade(home, destination, false)
        val candidates = listOf(destination) + JdParser.addressHints(fields).map { it.value }
        val to = candidates.firstNotNullOfOrNull { MetroPlaces.matchStation(network, it) }
            ?: return@runCatching degrade(home, destination, false)
        val result = estimateMetro(network, from, to)
        if (!result.degraded) {
            db.commuteDao().insert(com.rabbitc.jdassistance.data.db.CommuteEstimateEntity(
                jobId = jobId, origin = from.station, destination = to.station,
                city = network.city, mode = result.mode.name,
                routeSummary = result.routeSummary, minutes = result.minutes,
                transfers = result.transfers, walkKm = result.walkKm, fare = result.fare,
                cacheKey = commuteCacheKey(from.station, to.station, result.mode, network.version),
            ))
        }
        result
    }

    fun commute(jobId: Long): Flow<com.rabbitc.jdassistance.data.db.CommuteEstimateEntity?> =
        db.commuteDao().flowForJob(jobId)

    suspend fun setCommute(
        jobId: Long, origin: String, destination: String, mode: String,
        minutes: Int, transfers: Int, walkKm: Double, routeSummary: String, cacheKey: String,
    ) {
        db.commuteDao().insert(com.rabbitc.jdassistance.data.db.CommuteEstimateEntity(
            jobId = jobId, origin = origin, destination = destination,
            city = "", mode = mode, routeSummary = routeSummary,
            minutes = minutes, transfers = transfers, walkKm = walkKm, cacheKey = cacheKey,
        ))
    }

    fun events(jobId: Long): Flow<List<ApplicationEventEntity>> = db.applicationDao().events(jobId)

    suspend fun saveProvider(
        name: String, baseUrl: String, model: String, apiKey: String, contextWindow: Int = 0,
    ): Long {
        val encrypted = vault.encrypt(apiKey)
        val capabilities = if (contextWindow > 0) "{\"contextWindow\":$contextWindow}" else "{}"
        val id = db.providerDao().insert(AiProviderEntity(
            name = name, baseUrl = baseUrl, model = model, encryptedKey = encrypted,
            capabilitiesJson = capabilities,
        ))
        db.providerDao().clearDefault()
        db.providerDao().setDefault(id)
        return id
    }

    suspend fun updateProvider(id: Long, baseUrl: String, model: String, apiKey: String) {
        val existing = db.providerDao().get(id) ?: return
        db.providerDao().update(
            id, baseUrl, model,
            if (apiKey.isBlank()) existing.encryptedKey else vault.encrypt(apiKey),
            existing.capabilitiesJson, now(),
        )
    }

    suspend fun checkProvider(id: Long): Result<String> = runCatching {
        val p = db.providerDao().get(id) ?: throw AiException.Config("请先保存 AI 服务")
        ai.checkConnection(p.baseUrl, vault.decrypt(p.encryptedKey), p.model)
    }

    suspend fun setDefaultProvider(id: Long) {
        db.providerDao().clearDefault()
        db.providerDao().setDefault(id)
    }

    suspend fun deleteProvider(id: Long) {
        val wasDefault = db.providerDao().getDefault()?.id == id
        db.providerDao().delete(id)
        if (wasDefault) {
            db.providerDao().flowAll().first().firstOrNull()?.let { db.providerDao().setDefault(it.id) }
        }
    }

    /** 截图识别：仍走 SceneContext 唯一入口，结果只产出待确认字段，不直接落库。 */
    suspend fun extractJdFromImage(dataUrl: String): Result<JdFields> = runCatching {
        val provider = db.providerDao().getDefault()
            ?: throw AiException.Config("尚未配置 AI 服务，先到设置里填端点、模型和 Key")
        val prompt = Prompts.jdOcr()
        val plan = SceneContext.assemble(
            scene = Scene.BACKGROUND, history = emptyList(), currentText = prompt,
            currentImages = listOf(dataUrl), budget = SceneBudget.BACKGROUND.copy(maxTokens = 2_000),
        )
        val response = call(provider, Scene.BACKGROUND, vault.decrypt(provider.encryptedKey), plan, jsonMode = false)
        val extracted = JsonReply.parseObject<JdFields>(response.first)
            ?: throw AiException.EmptyReply("没有识别到结构化字段，请手动粘贴 JD")
        if (extracted.jdText.isBlank()) throw AiException.EmptyReply("未读到 JD 正文，请换一张更清晰的截图")
        JdParser.merge(JdParser.parse(extracted.jdText), extracted)
    }

    /**
     * 一次 AI 请求：历史按场景预算裁剪，摘要替代更旧的轮，调用后本地记账。
     * 上下文溢出时用更紧的预算重试一次；当前用户消息只落库一次。
     */
    suspend fun ask(
        scene: Scene, sessionKey: String, currentText: String,
        currentImages: List<String> = emptyList(), jobId: Long? = null,
        extraContext: String = "", budgetOverride: SceneBudget? = null,
        background: Boolean = false, allowTools: Boolean = true,
    ): Result<AskResult> = runCatching {
        val provider = db.providerDao().getDefault()
            ?: throw AiException.Config("尚未配置 AI 服务，先到设置里填端点、模型和 Key")
        val key = vault.decrypt(provider.encryptedKey)
        if (key.isBlank()) throw AiException.Config("API Key 为空")

        val summary = db.summaryDao().get(sessionKey)
        val fullHistory = loadHistory(sessionKey)
        val history = fullHistory.filter { it.id > (summary?.upToMessageId ?: 0L) }
        val baseBudget = budgetOverride ?: SceneBudget.forScene(if (background) Scene.BACKGROUND else scene)
        val window = contextWindow(provider)
        val toolNote = if (allowTools && !background && scene != Scene.BACKGROUND && jobId != null) {
            ToolRegistry.instruction()
        } else ""
        val extras = listOf(extraContext, toolNote).filter { it.isNotBlank() }.joinToString("\n\n")

        suspend fun planFor(budget: SceneBudget, extra: String, withSummary: Boolean, currentId: Long? = null) =
            SceneContext.assemble(
                scene = scene, history = history, currentId = currentId,
                currentText = currentText, currentImages = currentImages,
                job = jobId?.let { loadJobContext(it) },
                profile = profileSnapshot(),
                resumeSnippets = when (scene) {
                    Scene.BUDDY, Scene.BACKGROUND -> emptyList()
                    else -> resumeSnippets()
                },
                historySummary = summary?.summary?.takeIf { withSummary }.orEmpty(),
                extraContext = extra, budget = budget,
                lastVisibleAt = history.lastOrNull()?.createdAt?.takeIf { it > 0 },
                contextWindow = window,
            )

        var plan = planFor(baseBudget, extras, true)
        val userId = db.messageDao().insert(AiMessageEntity(
            sessionKey = sessionKey, role = "user", content = currentText,
            attachmentsJson = json.encodeToString(List(currentImages.size) { "[图片]" }),
        ))
        var completionTokens = 0
        var raw: String
        try {
            val first = call(provider, scene, key, plan)
            completionTokens += first.second
            raw = first.first
            if (raw.isBlank()) {
                val retry = call(provider, scene, key, plan, jsonMode = false)
                completionTokens += retry.second
                raw = retry.first
            }
        } catch (e: Throwable) {
            val tight = tightened(baseBudget)
            if (!isOverflow(e) || tight.maxTokens >= baseBudget.maxTokens) throw e
            plan = planFor(tight, "", false, currentId = userId)
            val retry = call(provider, scene, key, plan)
            completionTokens += retry.second
            raw = retry.first
            if (raw.isBlank()) {
                val plain = call(provider, scene, key, plan, jsonMode = false)
                completionTokens += plain.second
                raw = plain.first
            }
        }

        val reply = JsonReply.parse(raw)
        // 面试官常只返回 questions（text 为空），落库必须把题目写进去，
        // 否则下一轮历史里 assistant 是空消息，模型不知道问过什么。
        val storedText = reply.text.ifBlank { reply.questions.joinToString("\n") { it.q } }
        val assistantId = db.messageDao().insert(AiMessageEntity(
            sessionKey = sessionKey, role = "assistant", content = storedText,
        ))
        val toolResult = reply.toolCall?.let { executeTool(it, jobId) }
        scheduleCompaction(sessionKey, fullHistory + listOf(
            StoredMessage("user", currentText, id = userId, createdAt = now()),
            StoredMessage("assistant", storedText, id = assistantId, createdAt = now()),
        ))
        AskResult(
            reply = reply,
            estimatedTokens = plan.estimatedTokens + completionTokens,
            droppedTurns = plan.droppedTurns,
            toolResult = toolResult,
            pressureRatio = plan.pressureRatio,
        )
    }

    data class AskResult(
        val reply: ChatReply,
        val estimatedTokens: Int,
        val droppedTurns: Int,
        val toolResult: ToolResult? = null,
        val pressureRatio: Double = 0.0,
    )

    private suspend fun call(
        provider: AiProviderEntity, scene: Scene, key: String, plan: SceneContext.Plan, jsonMode: Boolean = true,
    ): Pair<String, Int> {
        val started = now()
        var success = false
        var completion = 0
        return try {
            val response = ai.complete(provider.baseUrl, key, provider.model, plan.messages, jsonMode = jsonMode)
            val text = response.choices.firstOrNull()?.message?.content.orEmpty()
            completion = TokenEstimator.estimate(text)
            success = true
            text to completion
        } finally {
            recordUsage(scene, provider.model, plan.estimatedTokens, completion, started, success)
        }
    }

    private suspend fun recordUsage(
        scene: Scene, model: String, promptTokens: Int, completionTokens: Int, started: Long, success: Boolean,
    ) {
        db.usageDao().insert(AiUsageEntity(
            scene = scene.name, model = model,
            estimatedPromptTokens = promptTokens, estimatedCompletionTokens = completionTokens,
            elapsedMs = now() - started, success = success,
        ))
    }

    private fun isOverflow(e: Throwable): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return e is AiException.TooLarge ||
            (e is AiException.BadRequest && listOf("context", "token", "length", "过长", "超出").any { msg.contains(it) })
    }

    private fun tightened(base: SceneBudget) = SceneBudget(
        maxTurns = 1, maxTokens = (base.maxTokens / 2).coerceAtLeast(800),
        resumeChars = 300, jdChars = 300, dynamicChars = 200,
        historyChars = 500, summaryChars = 0,
    )

    private suspend fun executeTool(call: ToolCallReply, jobId: Long?): ToolResult {
        if (!ToolRegistry.isKnown(call.name)) return ToolResult(call.name, false, "未知工具：${call.name}")
        return when (call.name) {
            ToolRegistry.PARSE_JD -> {
                val fields = JdParser.parse(call.arguments["text"].orEmpty())
                ToolResult(call.name, true, "已解析 ${fields.skills.size} 项技能，待确认 ${fields.needsConfirm.size} 项",
                    JdFields.toJson(fields))
            }
            ToolRegistry.ESTIMATE_COMMUTE -> {
                val id = call.arguments["jobId"]?.toLongOrNull() ?: jobId
                if (id == null) ToolResult(call.name, false, "缺少 jobId")
                else {
                    val profile = db.profileDao().get() ?: UserProfileEntity()
                    val result = estimateCommute(
                        id, profile.homeStation.ifBlank { profile.homeAddress },
                        call.arguments["destination"].orEmpty(),
                        call.arguments["city"] ?: profile.city,
                    )
                    result.fold(
                        onSuccess = {
                            ToolResult(call.name, !it.degraded,
                                if (it.degraded) it.note
                                else "${it.minutes} 分钟 · 换乘 ${it.transfers} 次 · ${it.routeSummary}",
                                json.encodeToString(mapOf("minutes" to it.minutes.toString(), "degraded" to it.degraded.toString())))
                        },
                        onFailure = { ToolResult(call.name, false, it.message.orEmpty()) },
                    )
                }
            }
            ToolRegistry.SCORE_JOB -> {
                val id = call.arguments["jobId"]?.toLongOrNull() ?: jobId
                val result = id?.let { scoreJob(it) }
                if (result == null) ToolResult(call.name, false, "找不到岗位")
                else ToolResult(call.name, true, "总分 ${result.total}；${result.explanation}",
                    json.encodeToString(mapOf("total" to result.total.toString(), "version" to result.weightsVersion)))
            }
            ToolRegistry.TAILOR_RESUME -> {
                val id = call.arguments["jobId"]?.toLongOrNull() ?: jobId
                val patches = id?.let { suggestResumePatches(it) }?.getOrNull().orEmpty()
                ToolResult(call.name, true, "生成 ${patches.size} 条待确认改写", json.encodeToString(patches))
            }
            ToolRegistry.TRACK_APPLICATION -> {
                val id = call.arguments["jobId"]?.toLongOrNull() ?: jobId
                val event = runCatching { PipelineEvent.valueOf(call.arguments["event"].orEmpty()) }.getOrNull()
                if (id == null || event == null) ToolResult(call.name, false, "缺少 jobId 或合法 event")
                else {
                    val ok = advance(id, event)
                    val stage = Stage.from(db.applicationDao().get(id)?.stage.orEmpty())
                    ToolResult(call.name, ok,
                        if (ok) "状态已更新，下一步：${ApplicationStateMachine.nextAction(stage)}" else "非法流转")
                }
            }
            else -> ToolResult(call.name, false, "未实现的工具")
        }
    }

    /** 更早的轮压成摘要：后台小预算、失败静默，同一会话同时只允许一个压缩任务。 */
    private fun scheduleCompaction(sessionKey: String, history: List<StoredMessage>) {
        if (!compacting.add(sessionKey)) return
        scope.launch {
            try {
                val summary = db.summaryDao().get(sessionKey)
                val decision = ConversationSummary.decide(history, summary?.upToMessageId ?: 0L)
                if (!decision.shouldCompact) return@launch
                val provider = db.providerDao().getDefault() ?: return@launch
                val plan = SceneContext.assemble(
                    scene = Scene.BACKGROUND, history = emptyList(),
                    currentText = ConversationSummary.prompt(decision.toSummarize),
                    budget = SceneBudget.BACKGROUND,
                )
                val response = call(provider, Scene.BACKGROUND, vault.decrypt(provider.encryptedKey), plan, jsonMode = false)
                val text = ConversationSummary.clean(response.first)
                if (text.isNotBlank()) {
                    db.summaryDao().save(SessionSummaryEntity(
                        sessionKey = sessionKey, summary = text,
                        upToMessageId = decision.cutoffMessageId,
                        sourceTurns = decision.sourceTurns,
                    ))
                }
            } catch (_: Throwable) {
                // 后台压缩失败不影响主流程；下一轮会再试。
            } finally {
                compacting.remove(sessionKey)
            }
        }
    }

    /** 简历改写建议：先过事实锁，违规条目直接丢弃，不把危险 diff 交给用户。 */
    suspend fun suggestResumePatches(jobId: Long): Result<List<ResumePatch>> = runCatching {
        val raw = db.resumeDao().get()?.rawText.orEmpty()
        if (raw.isBlank()) throw AiException.Config("先在主简历里写入事实原文")
        val prompt = Prompts.resumePatch()
        val result = ask(Scene.COACH, "job:$jobId:resume", prompt, jobId = jobId, allowTools = false)
        val patches = result.getOrThrow().reply.resumePatch.map {
            ResumePatch(it.section, it.before, it.after, it.reason, it.factIds)
        }
        val violations = ResumeFactLock.validate(patches, raw)
        if (violations.isNotEmpty()) patches.filterIndexed { index, _ ->
            ResumeFactLock.validate(listOf(patches[index]), raw).isEmpty()
        } else patches
    }

    suspend fun applyResumePatches(patches: List<ResumePatch>): Result<MasterResumeEntity> = runCatching {
        val current = db.resumeDao().get() ?: throw AiException.Config("还没有主简历")
        val applied = ResumeTailor.apply(current.rawText, patches)
        if (applied.violations.isNotEmpty()) throw AiException.Config(applied.violations.first())
        if (applied.applied == 0) throw AiException.Config("没有可应用的改写，原文没有匹配到")
        saveResume(applied.text)
    }

    suspend fun saveInterview(session: InterviewSessionEntity) = db.interviewDao().insert(session)

    /** 同一场面试的后续轮次更新原记录，避免退出后再次进入拿到旧题目。 */
    suspend fun updateInterview(session: InterviewSessionEntity) = db.interviewDao().update(session)

    fun interviews(jobId: Long): Flow<List<InterviewSessionEntity>> = db.interviewDao().flowForJob(jobId)

    suspend fun clearSession(sessionKey: String) {
        db.messageDao().clear(sessionKey)
        db.summaryDao().delete(sessionKey)
    }

    /**
     * 清空某个岗位的模拟面试历史：面试记录 + 面试官/复盘会话。
     * 只删面试相关会话，不动教练/搭子对话；放在同一事务里，避免「记录没了聊天还在」。
     */
    suspend fun clearInterviewHistory(jobId: Long) {
        db.withTransaction {
            db.interviewDao().deleteForJob(jobId)
            clearSession("job:$jobId:interviewer")
            clearSession("job:$jobId:review")
        }
    }

    suspend fun messages(sessionKey: String): Flow<List<AiMessageEntity>> = db.messageDao().flow(sessionKey)

    suspend fun usageToday(): Int {
        val from = now() - 24 * 3600 * 1000
        return (db.usageDao().promptTokensSince(from) ?: 0).toInt()
    }

    /**
     * 删除岗位：聊天/摘要靠 sessionKey 关联，Room 外键级联不到，必须显式删。
     * 三步放在同一事务里，避免「岗位没了但聊天还在」这种假删除。
     */
    suspend fun deleteJob(jobId: Long) {
        val prefix = jobSessionPrefix(jobId)
        db.withTransaction {
            db.messageDao().deleteByJobPrefix(prefix)
            db.summaryDao().deleteByJobPrefix(prefix)
            // 评分 / 通勤 / 投递 / 事件 / 面试由外键 CASCADE 删除。
            db.jobDao().delete(jobId)
        }
    }

    suspend fun exportBackup(): Result<String> = runCatching { backup.export() }

    suspend fun importBackup(text: String): Result<Unit> = runCatching { backup.import(text) }

    suspend fun weeklyReport(): com.rabbitc.jdassistance.domain.pipeline.WeeklyReport =
        com.rabbitc.jdassistance.domain.pipeline.JobCadence.weekly(
            db.jobDao().all().map { com.rabbitc.jdassistance.domain.pipeline.CadenceJob(it.createdAt) },
            db.applicationDao().allEvents().map {
                com.rabbitc.jdassistance.domain.pipeline.CadenceEvent(it.toStage, it.createdAt)
            },
        )

    private suspend fun loadHistory(sessionKey: String): List<StoredMessage> =
        db.messageDao().latest(sessionKey, 160).asReversed().map { msg ->
            val labels = json.runCatching { decodeFromString<List<String>>(msg.attachmentsJson) }
                .getOrDefault(emptyList())
            StoredMessage(msg.role, msg.content, labels.joinToString("\n"), msg.id, msg.createdAt)
        }

    private suspend fun loadJobContext(jobId: Long): JobContext {
        val fields = JdFields.from(db.jobDao().get(jobId)?.fieldsJson.orEmpty())
        val commute = db.commuteDao().latest(jobId)
        return JobContext(
            title = fields.title, company = fields.company,
            salary = if (fields.salaryMinK > 0) "${fields.salaryMinK}-${fields.salaryMaxK}K" else "",
            city = fields.city, skills = fields.skills.take(8),
            commuteNote = commute?.let { "单程 ${it.minutes} 分钟；${it.routeSummary}" }.orEmpty(),
        )
    }

    private suspend fun profileSnapshot(): ProfileContext {
        val p = db.profileDao().get() ?: return ProfileContext()
        return ProfileContext(p.city, p.targetRole, p.yearsExperience,
            "${p.expectedSalaryMinK}-${p.expectedSalaryMaxK}K")
    }

    private suspend fun resumeSnippets(): List<ResumeSnippet> {
        val raw = db.resumeDao().get()?.rawText.orEmpty()
        if (raw.isBlank()) return emptyList()
        return ResumeFactLock.facts(raw)
            .filter { it.kind != com.rabbitc.jdassistance.domain.resume.ResumeFact.Kind.OTHER }
            .map { ResumeSnippet(it.section, it.text) }
    }

    private fun contextWindow(provider: AiProviderEntity): Int? = runCatching {
        val obj = json.parseToJsonElement(provider.capabilitiesJson) as? JsonObject ?: return null
        obj["contextWindow"]?.jsonPrimitive?.intOrNull
    }.getOrNull()

    private fun now() = System.currentTimeMillis()

    companion object {
        @Volatile
        private var instance: AppRepository? = null
        fun get(context: Context): AppRepository = instance ?: synchronized(this) {
            instance ?: AppRepository(context.applicationContext).also { instance = it }
        }
    }
}
