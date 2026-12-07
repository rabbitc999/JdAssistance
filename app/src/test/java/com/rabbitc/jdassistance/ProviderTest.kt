package com.rabbitc.jdassistance

import com.rabbitc.jdassistance.ai.context.OutMessage
import com.rabbitc.jdassistance.ai.provider.OpenAiClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderTest {

    @Test
    fun `当前轮图片按OpenAI多模态part格式发送`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{}\"}}]}"))
        server.start()
        try {
            val client = OpenAiClient(OkHttpClient.Builder().build())
            val plan = listOf(
                OutMessage("system", "你是助手"),
                OutMessage("user", "读这张图", listOf("data:image/jpeg;base64,AAA")),
            )
            client.complete(server.url("/v1").toString(), "sk-test", "test-model", plan)
            val request = server.takeRequest()
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"type\":\"image_url\""))
            assertTrue(body.contains("data:image/jpeg;base64,AAA"))
            assertTrue(body.contains("\"type\":\"text\""))
            assertEquals("Bearer sk-test", request.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `纯文本请求仍使用字符串content避免兼容问题`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{}\"}}]}"))
        server.start()
        try {
            val client = OpenAiClient(OkHttpClient.Builder().build())
            client.complete(server.url("/v1").toString(), "sk-test", "test-model",
                listOf(OutMessage("user", "你好")))
            val body = server.takeRequest().body.readUtf8()
            assertTrue(body.contains("\"content\":\"你好\""))
        } finally {
            server.shutdown()
        }
    }
}
