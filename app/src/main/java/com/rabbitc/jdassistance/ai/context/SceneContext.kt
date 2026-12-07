package com.rabbitc.jdassistance.ai.context

import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.ai.prompt.ScenePrompts
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.max

/**
 * 场景化上下文组装：**所有 AI 请求的唯一入口**。
 *
 * 省钱的四道闸：
 * 1. 稳定 system 前缀可缓存，动态事实放后面；
 * 2. 历史只发完整轮，按轮淘汰，不拆轮；
 * 3. 简历只带与当前岗位相关的片段，JD 只带摘要，绝不每轮全量；
 * 4. 一次性背景只活在本轮；后台任务走独立小预算。
 *
 * DSH 口径的补充约束：
 * 5. 更早的历史先压缩成滚动摘要（由仓库侧后台任务生成），只留一小段；
 * 6. 时间块带「距上一条可见消息的间隔」，并紧挨当前消息；
 * 7. 模型窗口压力按 contextWindow 做二次裁剪；溢出时仓库侧用更紧的预算重试一次。
 *
 * 顺序固定：system → 完整历史轮 → 动态快照(<system-reminder>) → 时间块 → 当前消息。
 */
object SceneContext {

    data class Plan(
        val scene: Scene,
        val messages: List<OutMessage>,
        val includedTurns: Int,
        val droppedTurns: Int,
        val estimatedTokens: Int,
        val budget: SceneBudget,
        val contextHash: String,
        /** 摘要是否进入本轮动态快照。 */
        val summaryIncluded: Boolean = false,
        /** 相对模型上下文窗口的估算占用；adapter 不公布容量时为 0。 */
        val pressureRatio: Double = 0.0,
        val contextWindow: Int = 0,
    ) {
        val truncated: Boolean get() = droppedTurns > 0
    }

    data class Turn(val user: StoredMessage, val replies: List<StoredMessage>) {
        val complete: Boolean get() = replies.isNotEmpty()
    }

    /**
     * @param history 时间正序的历史；可含当前 user id，会被剔除
     * @param currentId 当前消息 id，历史里同 id 的条目不计入（重试时必需）
     * @param currentText 当前用户输入
     * @param currentImages 仅当前轮携带的图片 data-url
     * @param historySummary 更早历史的滚动摘要；来自本地库，不进入聊天历史
     * @param lastVisibleAt 上一条模型可见消息的时间，用于渲染「距今多久」
     * @param contextWindow 当前模型公布的上下文容量；空则不启用压力裁剪
     * @param extraContext 一次性背景（工具结果、面试追问材料等），不落库、下一轮自动消失
     */
    fun assemble(
        scene: Scene,
        history: List<StoredMessage>,
        currentId: Long? = null,
        currentText: String,
        currentImages: List<String> = emptyList(),
        job: JobContext? = null,
        profile: ProfileContext? = null,
        resumeSnippets: List<ResumeSnippet> = emptyList(),
        historySummary: String = "",
        extraContext: String = "",
        budget: SceneBudget = SceneBudget.forScene(scene),
        now: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        lastVisibleAt: Long? = null,
        contextWindow: Int? = null,
    ): Plan {
        val effectiveBudget = clampToWindow(budget, contextWindow)
        val turns = completeTurns(history, currentId)

        val summary = historySummary.trim().take(effectiveBudget.summaryChars)
        val jobBrief = briefJob(job, effectiveBudget.jdChars)
        val resumeBrief = briefResume(resumeSnippets, job, effectiveBudget.resumeChars)
        val dynamic = buildDynamic(jobBrief, resumeBrief, profile, summary, effectiveBudget.dynamicChars)
        val time = renderTime(now, zoneId, lastVisibleAt)
        val current = OutMessage("user", currentText, currentImages)

        val fixed = TokenEstimator.estimate(ScenePrompts.stable(scene)) +
            TokenEstimator.estimate(dynamic) + TokenEstimator.estimate(time) +
            TokenEstimator.estimate(listOf(current)) + TokenEstimator.estimate(extraContext)

        val picked = fitBudget(turns, effectiveBudget, fixed)
        val messages = ArrayList<OutMessage>(picked.size * 2 + 5)
        messages += OutMessage("system", ScenePrompts.stable(scene))
        picked.forEach { turn ->
            messages += OutMessage("user", withPlaceholder(turn.user))
            turn.replies.forEach { messages += OutMessage("assistant", withPlaceholder(it)) }
        }
        if (dynamic.isNotBlank()) messages += OutMessage("user", dynamic)
        if (extraContext.isNotBlank()) messages += OutMessage("user", extraContext)
        if (time.isNotBlank()) messages += OutMessage("user", time)
        messages += current

        val estimated = TokenEstimator.estimate(messages)
        val window = contextWindow?.takeIf { it > 0 } ?: 0
        return Plan(
            scene = scene,
            messages = messages,
            includedTurns = picked.size,
            droppedTurns = turns.size - picked.size,
            estimatedTokens = estimated,
            budget = effectiveBudget,
            contextHash = hash(dynamic),
            summaryIncluded = summary.isNotBlank(),
            pressureRatio = if (window > 0) estimated.toDouble() / window else 0.0,
            contextWindow = window,
        )
    }

    /** 只保留完整 user→assistant 轮；孤儿 assistant 与半截 user 丢弃。 */
    fun completeTurns(history: List<StoredMessage>, currentId: Long?): List<Turn> {
        val ordered = history.filter { currentId == null || it.id == 0L || it.id != currentId }
        val out = ArrayList<Turn>()
        var pendingUser: StoredMessage? = null
        var replies = ArrayList<StoredMessage>()

        fun flush() {
            val u = pendingUser
            if (u != null && replies.isNotEmpty()) out += Turn(u, replies.toList())
            replies = ArrayList()
        }

        ordered.forEach { m ->
            when (m.role) {
                "user" -> { flush(); pendingUser = m }
                "assistant" -> if (pendingUser != null) replies += m
                else -> Unit
            }
        }
        flush()
        return out
    }

    /**
     * 从最新轮往前取；预算不够就丢弃整轮（从最旧开始），绝不把一轮拆开。
     * 当前动态快照永远保留。
     */
    private fun fitBudget(turns: List<Turn>, budget: SceneBudget, fixedTokens: Int): List<Turn> {
        if (turns.isEmpty() || budget.maxTurns == 0) return emptyList()
        val picked = ArrayList<Turn>()
        var chars = 0
        var tokens = fixedTokens
        for (turn in turns.asReversed()) {
            val size = turn.user.content.length + turn.replies.sumOf { it.content.length } + 16
            val cost = TokenEstimator.estimate(turn.user.content) +
                turn.replies.sumOf { TokenEstimator.estimate(it.content) }
            if (picked.isNotEmpty() &&
                (picked.size >= budget.maxTurns || chars + size > budget.historyChars || tokens + cost > budget.maxTokens)
            ) break
            picked += turn
            chars += size
            tokens += cost
        }
        return picked.asReversed()
    }

    /** 窗口容量优先于场景预算：留 1024 token 给输出，再打 8 折防估算误差。 */
    private fun clampToWindow(budget: SceneBudget, contextWindow: Int?): SceneBudget {
        val window = contextWindow?.takeIf { it > 0 } ?: return budget
        val usable = (window - 1024).coerceAtLeast(512)
        val capped = (usable * 0.8).toInt().coerceAtLeast(512)
        return if (capped >= budget.maxTokens) budget else budget.copy(maxTokens = capped)
    }

    private fun withPlaceholder(m: StoredMessage): String {
        val marker = m.attachmentPlaceholder.takeIf { it.isNotBlank() } ?: return m.content
        return if (m.content.contains(marker) || m.content.isBlank()) {
            m.content.ifBlank { marker }
        } else {
            m.content + "\n" + marker
        }
    }

    /** 岗位摘要：只给判断所需字段；完整 JD 在工具里，不进每轮消息。 */
    internal fun briefJob(job: JobContext?, maxChars: Int): String {
        if (job == null || maxChars <= 0) return ""
        val line = listOfNotNull(
            job.title.takeIf { it.isNotBlank() }?.let { "职位：$it" },
            job.company.takeIf { it.isNotBlank() }?.let { "公司：$it" },
            job.salary.takeIf { it.isNotBlank() }?.let { "薪资：$it" },
            job.city.takeIf { it.isNotBlank() }?.let { "城市：$it" },
            job.skills.takeIf { it.isNotEmpty() }?.let { "技能：${it.joinToString("、")}" },
            job.scoreExplanation.takeIf { it.isNotBlank() }?.let { "评分解释：$it" },
            job.commuteNote.takeIf { it.isNotBlank() }?.let { "通勤：$it" },
            job.risks.takeIf { it.isNotEmpty() }?.let { "风险：${it.joinToString("；")}" },
        ).joinToString("\n")
        return line.take(maxChars)
    }

    /** 简历片段：按岗位技能命中优先，截断到预算；buddy 模式几乎不带简历。 */
    internal fun briefResume(
        snippets: List<ResumeSnippet>, job: JobContext?, maxChars: Int,
    ): String {
        if (snippets.isEmpty() || maxChars <= 0) return ""
        val keywords = job?.skills?.map { it.lowercase() }.orEmpty()
        val ranked = snippets.sortedByDescending { s ->
            keywords.count { k -> s.text.lowercase().contains(k) }
        }
        val out = StringBuilder()
        for (s in ranked) {
            val line = "[${s.section}] ${s.text}\n"
            if (out.length + line.length > maxChars) break
            out.append(line)
        }
        return out.toString().trim()
    }

    private fun buildDynamic(
        jobBrief: String, resumeBrief: String, profile: ProfileContext?,
        summary: String, maxChars: Int,
    ): String {
        val profileLine = profile?.let {
            listOfNotNull(
                it.city.takeIf { it.isNotBlank() }?.let { v -> "城市：$v" },
                it.targetRole.takeIf { it.isNotBlank() }?.let { v -> "目标岗位：$v" },
                it.yearsExperience.takeIf { it > 0 }?.let { v -> "经验：$v 年" },
                it.expectedSalary.takeIf { it.isNotBlank() }?.let { v -> "期望薪资：$v" },
            ).joinToString(" ")
        }.orEmpty()

        val body = listOfNotNull(
            "更早对话摘要：".takeIf { summary.isNotBlank() }?.plus("\n$summary"),
            "当前岗位：".takeIf { jobBrief.isNotBlank() }?.plus("\n$jobBrief"),
            "相关简历事实：".takeIf { resumeBrief.isNotBlank() }?.plus("\n$resumeBrief"),
            "我的情况：".takeIf { profileLine.isNotBlank() }?.plus(profileLine),
        ).joinToString("\n\n")
        if (body.isBlank()) return ""
        val header = ScenePrompts.CONTEXT_HEADER + "\n"
        val footer = "\n" + ScenePrompts.CONTEXT_FOOTER
        // 截断正文而不是整个包裹，确保 </system-reminder> 永远完整。
        val limited = if (header.length + body.length + footer.length > maxChars + 200) {
            body.take(maxChars.coerceAtLeast(0)) + "\n…（摘要已截断）"
        } else body
        return header + limited + footer
    }

    private fun renderTime(now: Long, zoneId: ZoneId, lastVisibleAt: Long?): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zoneId)
        val elapsed = lastVisibleAt?.let { max(0L, (now - it) / 1000) }
        val gap = elapsed?.let { s ->
            when {
                s < 60 -> "距上一条消息 ${s} 秒"
                s < 3600 -> "距上一条消息 ${s / 60} 分钟"
                s < 86400 -> "距上一条消息 ${s / 3600} 小时"
                else -> "距上一条消息 ${s / 86400} 天"
            }
        }.orEmpty()
        return "<system-reminder>\n当前时间：" +
            zdt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) +
            "（${zoneId.id}）" +
            (if (gap.isNotBlank()) "\n$gap" else "") +
            "\n</system-reminder>"
    }

    private fun hash(text: String): String {
        if (text.isEmpty()) return "empty"
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
