package com.rabbitc.jdassistance.ai.reply

import com.rabbitc.jdassistance.ai.tools.ToolCallReply
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ScoreReply(
    val total: Int = 0,
    val breakdown: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
)

@Serializable
data class ResumePatchReply(
    val section: String = "",
    val before: String = "",
    val after: String = "",
    val reason: String = "",
    @SerialName("fact_ids") val factIds: List<String> = emptyList(),
)

@Serializable
data class QuestionReply(
    val q: String = "",
    val why: String = "",
    @SerialName("good_answer_hint") val goodAnswerHint: String = "",
)

@Serializable
data class ChatReply(
    val text: String = "",
    val score: ScoreReply? = null,
    @SerialName("resume_patch") val resumePatch: List<ResumePatchReply> = emptyList(),
    val questions: List<QuestionReply> = emptyList(),
    @SerialName("tool_call") val toolCall: ToolCallReply? = null,
)

/**
 * JSON Output 解析容错：代码围栏、前后解释、截断 JSON、纯文本回退。
 * 返回空内容时调用方关闭 response_format 重试一次。
 */
object JsonReply {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parse(raw: String): ChatReply {
        val cleaned = stripFence(raw)
        val candidate = extractObject(cleaned) ?: return ChatReply(text = raw.trim())
        return runCatching { json.decodeFromString<ChatReply>(candidate) }
            .getOrNull()
            ?: runCatching { json.decodeFromString<ChatReply>(repair(candidate)) }
                .getOrNull()
            ?: ChatReply(text = raw.trim())
    }

    /** 结构化任务（截图识别等）用同一套容错解析，避免每处各写一份 JSON 清理。 */
    inline fun <reified T> parseObject(raw: String): T? {
        val candidate = extractObject(stripFence(raw)) ?: return null
        return runCatching { json.decodeFromString<T>(candidate) }
            .getOrNull()
            ?: runCatching { json.decodeFromString<T>(repair(candidate)) }.getOrNull()
    }

    fun stripFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val body = trimmed.removePrefix("```").let {
            if (it.startsWith("json") || it.startsWith("JSON")) it.substring(4) else it
        }
        val end = body.lastIndexOf("```")
        return (if (end > 0) body.substring(0, end) else body).trim()
    }

    /** 取第一对配平的 { }，忽略前后解释文字。 */
    fun extractObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    /** 截断 JSON：补齐未闭合的字符串与括号；补不回来就交给纯文本回退。 */
    fun repair(text: String): String {
        val out = StringBuilder(text)
        var depth = 0
        var inString = false
        var escaped = false
        text.forEach { c ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else when (c) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> depth--
            }
        }
        if (inString) out.append('"')
        repeat(depth.coerceAtLeast(0)) { out.append('}') }
        return out.toString()
    }
}
