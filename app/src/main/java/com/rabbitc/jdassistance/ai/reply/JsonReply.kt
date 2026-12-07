package com.rabbitc.jdassistance.ai.reply

import com.rabbitc.jdassistance.ai.tools.ToolCallReply
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
 * 线上兼容层：模型有时把 questions 写成字符串数组 ["问题？"]，
 * 有时写成对象数组 [{"q":"问题？"}]。领域层只认对象，这里统一归一化。
 */
@Serializable
private data class ChatReplyWire(
    val text: String = "",
    val score: ScoreReply? = null,
    @SerialName("resume_patch") val resumePatch: List<ResumePatchReply> = emptyList(),
    val questions: List<JsonElement> = emptyList(),
    @SerialName("tool_call") val toolCall: ToolCallReply? = null,
)

/**
 * JSON Output 解析容错：代码围栏、前后解释、截断 JSON、纯文本回退。
 * 任何情况下都不把原始 JSON 当成给用户看的正文——最多只取 text 字段。
 */
object JsonReply {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parse(raw: String): ChatReply {
        val cleaned = stripFence(raw).trim()
        // 面试等任务要求「只输出 questions 数组」，模型会返回裸数组 [...]。
        // 直接找 { 会把数组里第一个问题对象当成整个回复，导致题目全部丢失。
        if (cleaned.startsWith("[")) {
            parseQuestionsArray(cleaned)?.let { return it }
        }
        val candidate = extractObject(cleaned)
        if (candidate != null) {
            decodeChat(candidate)?.let { return it }
            val repaired = repair(candidate)
            if (repaired != candidate) decodeChat(repaired)?.let { return it }
            val fixed = repair(repaired)
            if (fixed != repaired) decodeChat(fixed)?.let { return it }
            // 凑不齐整个对象也要把 text 拿出来，绝不在气泡里显示 JSON 源码
            extractText(repaired).takeIf { it.isNotBlank() }?.let { return ChatReply(text = it) }
        }
        return ChatReply(text = if (cleaned.startsWith("{") || cleaned.startsWith("[")) "" else cleaned)
    }

    /** 裸问题数组：包成 {"questions":[...]} 走同一套归一化，字符串/对象两种写法都收。 */
    private fun parseQuestionsArray(text: String): ChatReply? {
        val wrapped = """{"questions":${repair(text)}}"""
        return decodeChat(wrapped)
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

    /** 取第一对配平的 { }；没闭合时返回从第一个 { 到末尾，交给 [repair] 补齐。 */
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
        return text.substring(start)
    }

    /** 截断 JSON 补齐：用栈记住开括号种类，反向补回对应的 } / ]。 */
    fun repair(text: String): String {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (c in text) {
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
                '{', '[' -> stack.addLast(c)
                '}', ']' -> if (stack.isNotEmpty()) stack.removeLast()
            }
        }
        val out = StringBuilder(text)
        if (inString) out.append('"')
        while (stack.isNotEmpty()) {
            out.append(if (stack.removeLast() == '{') '}' else ']')
        }
        return out.toString()
    }

    private fun decodeChat(candidate: String): ChatReply? = runCatching {
        val wire = json.decodeFromString<ChatReplyWire>(candidate)
        ChatReply(
            text = wire.text,
            score = wire.score,
            resumePatch = wire.resumePatch,
            questions = wire.questions.map(::toQuestion),
            toolCall = wire.toolCall,
        )
    }.getOrNull()

    private fun toQuestion(element: JsonElement): QuestionReply = when (element) {
        is JsonPrimitive -> QuestionReply(q = element.content)
        is JsonObject -> runCatching {
            json.decodeFromJsonElement(QuestionReply.serializer(), element)
        }.getOrNull()
            ?: QuestionReply(q = element["q"]?.asPrimitiveOrNull()?.content.orEmpty())
        else -> QuestionReply()
    }

    /** 从截断/字段类型异常的 JSON 里抢救 text，返回纯文本。 */
    private fun extractText(candidate: String): String = runCatching {
        val element = json.parseToJsonElement(candidate)
        (element as? JsonObject)?.get("text")?.asPrimitiveOrNull()?.content.orEmpty()
    }.getOrDefault("")

    private fun JsonElement.asPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
}
