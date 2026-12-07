package com.rabbitc.jdassistance.ai.context

import com.rabbitc.jdassistance.ai.prompt.Scene

/**
 * 保守 token 估算：中文按 1 字 ≈ 1 token，英文/数字按 4 字符 ≈ 1 token。
 * 只用于预算闸和账单异常发现，不冒充服务商的精确计费。
 */
object TokenEstimator {
    fun estimate(text: String): Int {
        if (text.isEmpty()) return 0
        var cjk = 0
        var other = 0
        text.forEach { ch ->
            when {
                ch.code in 0x4E00..0x9FFF || ch.code in 0x3040..0x30FF || ch.code in 0xAC00..0xD7AF -> cjk++
                ch.isWhitespace() -> Unit
                else -> other++
            }
        }
        return cjk + (other + 3) / 4 + 4
    }

    fun estimate(messages: List<OutMessage>): Int =
        messages.sumOf { estimate(it.content) + 4 }
}

/** 场景预算。后台任务单独一档，失败静默，不挤占主流程。 */
data class SceneBudget(
    val maxTurns: Int,
    val maxTokens: Int,
    val resumeChars: Int,
    val jdChars: Int,
    val dynamicChars: Int,
    val historyChars: Int,
    /** 更早历史的滚动摘要字数上限；与完整轮互斥，避免二次膨胀。 */
    val summaryChars: Int = 200,
) {
    companion object {
        /** 聊天主流程：历史默认只带 6 轮，简历/JD 摘要严格限量。 */
        val COACH = SceneBudget(
            maxTurns = 6, maxTokens = 6_000,
            resumeChars = 900, jdChars = 700, dynamicChars = 500, historyChars = 3_200,
            summaryChars = 320,
        )
        val BUDDY = SceneBudget(
            maxTurns = 4, maxTokens = 4_000,
            resumeChars = 300, jdChars = 400, dynamicChars = 300, historyChars = 2_000,
        )
        val INTERVIEWER = SceneBudget(
            maxTurns = 8, maxTokens = 7_000,
            resumeChars = 900, jdChars = 1_000, dynamicChars = 400, historyChars = 3_600,
            summaryChars = 360,
        )
        /** 复盘 / 摘要 / 画像：一次性、独立预算，默认小。 */
        val BACKGROUND = SceneBudget(
            maxTurns = 0, maxTokens = 1_500,
            resumeChars = 300, jdChars = 300, dynamicChars = 200, historyChars = 600,
        )

        fun forScene(scene: Scene, override: SceneBudget? = null): SceneBudget = override ?: when (scene) {
            Scene.COACH -> COACH
            Scene.BUDDY -> BUDDY
            Scene.INTERVIEWER -> INTERVIEWER
            Scene.BACKGROUND -> BACKGROUND
        }
    }
}
