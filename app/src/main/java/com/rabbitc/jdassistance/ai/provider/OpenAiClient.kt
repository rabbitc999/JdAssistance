package com.rabbitc.jdassistance.ai.provider

import com.rabbitc.jdassistance.ai.context.OutMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSources
import java.util.concurrent.TimeUnit

@Serializable
data class WireMessage(
    val role: String,
    val content: String,
)

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<JsonObject>,
    val temperature: Double = 0.3,
    @SerialName("max_tokens") val maxTokens: Int = 1000,
    @SerialName("response_format") val responseFormat: ResponseFormat? = ResponseFormat(),
    val stream: Boolean = false,
)

@Serializable
data class ResponseFormat(val type: String = "json_object")

@Serializable
data class ChatResponse(
    val choices: List<Choice> = emptyList(),
    val usage: Usage? = null,
) {
    @Serializable
    data class Choice(val message: WireMessage = WireMessage("", ""))

    @Serializable
    data class Usage(
        @SerialName("prompt_tokens") val promptTokens: Int = 0,
        @SerialName("completion_tokens") val completionTokens: Int = 0,
    )
}

@Serializable
data class StreamChunk(val choices: List<StreamChoice> = emptyList()) {
    @Serializable
    data class StreamChoice(val delta: WireMessage = WireMessage("", ""))
}

/**
 * 只支持 OpenAI 兼容 Chat Completions。
 * 不在这里拼 prompt、不读写数据库；调用方传组装好的 messages。
 */
class OpenAiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** OpenAI 兼容多模态：只有当前轮带图片时才把 content 变成 part 数组。 */
    private fun outgoing(message: OutMessage): JsonObject = buildJsonObject {
        put("role", JsonPrimitive(message.role))
        if (message.images.isEmpty()) {
            put("content", JsonPrimitive(message.content))
        } else {
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", JsonPrimitive("text"))
                    put("text", JsonPrimitive(message.content))
                })
                message.images.forEach { url ->
                    add(buildJsonObject {
                        put("type", JsonPrimitive("image_url"))
                        put("image_url", buildJsonObject { put("url", JsonPrimitive(url)) })
                    })
                }
            })
        }
    }

    suspend fun complete(
        baseUrl: String, apiKey: String, model: String, messages: List<OutMessage>,
        maxTokens: Int = 1000, jsonMode: Boolean = true,
    ): ChatResponse = withContext(Dispatchers.IO) {
        val wire = messages.map(::outgoing)
        val body = json.encodeToString(
            ChatRequest(model, wire, maxTokens = maxTokens,
                responseFormat = if (jsonMode) ResponseFormat() else null),
        ).toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(endpoint(baseUrl))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw classifyHttpError(response.code, text)
            json.decodeFromString<ChatResponse>(text)
        }
    }

    /** SSE 流式：只产出正文片段，完整落库由调用方负责（停止/失败不写半截）。 */
    fun stream(
        baseUrl: String, apiKey: String, model: String, messages: List<OutMessage>,
        maxTokens: Int = 1000,
    ): Flow<String> = callbackFlow {
        val wire = messages.map(::outgoing)
        val body = json.encodeToString(
            ChatRequest(model, wire, maxTokens = maxTokens, responseFormat = null, stream = true),
        ).toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(endpoint(baseUrl))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body)
            .build()
        val source = EventSources.createFactory(client).newEventSource(
            request,
            object : okhttp3.sse.EventSourceListener() {
                override fun onEvent(
                    eventSource: EventSource, id: String?, type: String?, data: String,
                ) {
                    if (data.trim() == "[DONE]") { close(); return }
                    runCatching { json.decodeFromString<StreamChunk>(data) }
                        .getOrNull()
                        ?.choices?.firstOrNull()?.delta?.content
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { trySend(it) }
                }

                override fun onFailure(
                    eventSource: EventSource, t: Throwable?, response: Response?,
                ) {
                    val error = when {
                        response != null && !response.isSuccessful ->
                            classifyHttpError(response.code, response.body?.string().orEmpty())
                        t is AiException -> t
                        else -> AiException.Network(t?.message ?: "流式请求失败")
                    }
                    close(error)
                }
            },
        )
        awaitClose { source.cancel() }
    }

    suspend fun checkConnection(baseUrl: String, apiKey: String, model: String): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(modelsEndpoint(baseUrl))
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            client.newCall(request).execute().use { response: Response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw classifyHttpError(response.code, text)
                "连接成功：HTTP ${response.code}"
            }
        }

    companion object {
        fun endpoint(baseUrl: String): String {
            val base = baseUrl.trim().trimEnd('/')
            return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        }

        fun modelsEndpoint(baseUrl: String): String {
            val base = baseUrl.trim().trimEnd('/')
            val root = base.removeSuffix("/chat/completions")
            return "$root/models"
        }
    }
}
