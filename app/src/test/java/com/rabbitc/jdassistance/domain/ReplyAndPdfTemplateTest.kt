package com.rabbitc.jdassistance.domain

import com.rabbitc.jdassistance.ai.reply.JsonReply
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 回复容错与 PDF 模板：纯函数，不触网、不依赖 Android 运行时。 */
class ReplyAndPdfTemplateTest {

    @Test
    fun `字符串数组形式的questions也能拿到题目`() {
        val raw = """{"text":"分析完毕","score":null,"resume_patch":null,"questions":["这个岗位值得投吗？"]}"""
        val reply = JsonReply.parse(raw)
        assertEquals("分析完毕", reply.text)
        assertEquals("这个岗位值得投吗？", reply.questions.first().q)
    }

    @Test
    fun `对象数组形式的questions保持兼容`() {
        val raw = """{"text":"面试官","questions":[{"q":"介绍一下你自己","why":"开场","good_answer_hint":"真实经历"}]}"""
        val reply = JsonReply.parse(raw)
        assertEquals("介绍一下你自己", reply.questions.first().q)
        assertEquals("真实经历", reply.questions.first().goodAnswerHint)
    }

    @Test
    fun `截断的JSON只把text显示给用户`() {
        val raw = """{"text":"先说结论：值得投","score":null,"questions":["关于岗位职责的原文是什"""
        val reply = JsonReply.parse(raw)
        assertEquals("先说结论：值得投", reply.text)
        assertTrue(reply.text.contains("值得投"))
    }

    @Test
    fun `纯文本回复原样保留`() {
        assertEquals("普通回答", JsonReply.parse("普通回答").text)
    }

    @Test
    fun `错误格式的JSON不会把源码丢给用户`() {
        val reply = JsonReply.parse("""{"broken": true""")
        assertEquals("", reply.text)
    }

    @Test
    fun `repair按括号类型补齐`() {
        assertEquals("""{"a":[1,2]}""", JsonReply.repair("""{"a":[1,2"""))
        assertEquals("""{"a":{"b":1}}""", JsonReply.repair("""{"a":{"b":1"""))
    }

    @Test
    fun `三款模板齐备且非法id回退经典`() {
        assertEquals(3, PdfTemplates.all.size)
        assertEquals(PdfTemplates.CLASSIC, PdfTemplates.normalize(null))
        assertEquals(PdfTemplates.CLASSIC, PdfTemplates.normalize("不存在的模板"))
        assertEquals(PdfTemplates.MODERN, PdfTemplates.normalize(PdfTemplates.MODERN))
        assertTrue(PdfTemplates.all.any { it.centerName })
        assertTrue(PdfTemplates.all.any { !it.divider })
    }
}
