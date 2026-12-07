package com.rabbitc.jdassistance.ai.context

import com.rabbitc.jdassistance.ai.prompt.Prompts

/**
 * 滚动摘要：把「更早的完整轮」压成一小段，进入下一轮的动态快照。
 *
 * 与 DSH 的压缩口径一致：
 * - 只按完整轮切分，绝不拆轮；
 * - 摘要由后台小预算任务生成，失败不影响主流程；
 * - 摘要与「当前可见历史」互斥，cutoff 之前的消息不再重复计费；
 * - 摘要本身不写进聊天历史，只落在 ai_session_summary 表。
 */
object ConversationSummary {

    const val DEFAULT_KEEP_TURNS = 6
    const val DEFAULT_MAX_SUMMARY_CHARS = 400

    data class Decision(
        val shouldCompact: Boolean,
        val cutoffMessageId: Long = 0L,
        val toSummarize: List<StoredMessage> = emptyList(),
        val remaining: List<StoredMessage> = emptyList(),
        val sourceTurns: Int = 0,
    )

    /**
     * @param history 时间正序、未裁剪的历史
     * @param upToMessageId 上次摘要已覆盖到的消息 id
     */
    fun decide(
        history: List<StoredMessage>,
        upToMessageId: Long = 0L,
        keepTurns: Int = DEFAULT_KEEP_TURNS,
    ): Decision {
        val visible = history.filter { it.id > upToMessageId }
        val turns = SceneContext.completeTurns(visible, null)
        if (turns.size <= keepTurns) return Decision(false, upToMessageId, emptyList(), visible)
        val cut = turns.size - keepTurns
        val cutoff = turns[cut - 1].replies.lastOrNull()?.id
            ?: turns[cut - 1].user.id
            .takeIf { it > 0 }
            ?: return Decision(false, upToMessageId, emptyList(), visible)
        return Decision(
            shouldCompact = true,
            cutoffMessageId = cutoff,
            toSummarize = visible.filter { it.id <= cutoff },
            remaining = visible.filter { it.id > cutoff },
            sourceTurns = cut,
        )
    }

    /** 摘要任务 prompt：只压事实和已决定事项，不新增结论。文案在 prompts/task_summary.tmpl。 */
    fun prompt(messages: List<StoredMessage>, maxChars: Int = 3_000): String {
        val body = messages.joinToString("\n") { "${it.role}：${it.content.take(400)}" }.take(maxChars)
        return Prompts.summary(body)
    }

    /** 摘要清洗：去代码围栏、去 Markdown 符号、限长；空结果视为失败。 */
    fun clean(raw: String, maxChars: Int = DEFAULT_MAX_SUMMARY_CHARS): String {
        val text = raw.trim().removePrefix("```").removeSuffix("```")
            .replace(Regex("(?m)^[#*>\\-]\\s*"), "")
            .replace("**", "")
            .trim()
        return text.take(maxChars)
    }
}
