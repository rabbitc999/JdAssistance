package com.rabbitc.jdassistance.ai.tools

import com.rabbitc.jdassistance.ai.prompt.Prompts
import kotlinx.serialization.Serializable

/**
 * 模型只能提出工具调用意图，确定性计算一律在客户端完成。
 * 工具结果默认只作为一次性 extraContext 进入下一轮，不写进聊天历史、不重复计费。
 */
@Serializable
data class ToolCallReply(
    val name: String = "",
    val arguments: Map<String, String> = emptyMap(),
)

@Serializable
data class ToolResult(
    val name: String,
    val ok: Boolean,
    val summary: String,
    val dataJson: String = "{}",
)

object ToolRegistry {
    const val PARSE_JD = "parse_jd"
    const val ESTIMATE_COMMUTE = "estimate_commute"
    const val SCORE_JOB = "score_job"
    const val TAILOR_RESUME = "tailor_resume"
    const val TRACK_APPLICATION = "track_application"

    private data class Spec(val name: String, val args: String, val note: String)
    private val specs = listOf(
        Spec(PARSE_JD, "text", "把 JD 原文抽成结构化字段"),
        Spec(ESTIMATE_COMMUTE, "origin,destination,city", "算单程通勤，不允许自行估算分钟"),
        Spec(SCORE_JOB, "jobId", "按当前权重算分并给出分项"),
        Spec(TAILOR_RESUME, "jobId", "基于主简历生成改写 diff，不直接落稿"),
        Spec(TRACK_APPLICATION, "jobId,event", "推进投递状态机"),
    )

    fun instruction(): String = Prompts.tools(specs.map { Triple(it.name, it.args, it.note) })

    fun isKnown(name: String): Boolean = specs.any { it.name == name }
}
