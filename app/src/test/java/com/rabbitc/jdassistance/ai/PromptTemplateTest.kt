package com.rabbitc.jdassistance.ai

import com.rabbitc.jdassistance.ai.context.ConversationSummary
import com.rabbitc.jdassistance.ai.context.StoredMessage
import com.rabbitc.jdassistance.ai.prompt.PromptTemplates
import com.rabbitc.jdassistance.ai.prompt.Prompts
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.ai.prompt.ScenePrompts
import com.rabbitc.jdassistance.ai.tools.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词模板回归：改 `.tmpl` 之后先跑这里。
 *
 * 这些断言不是「文案长什么样」，而是「文案必须保住的那几件事」——
 * 事实锁、JSON 字段、上下文标签、变量替换。文案随便改，这几条不能破。
 */
class PromptTemplateTest {

    private val scenePrompts = Scene.entries.associateWith { ScenePrompts.stable(it) }

    @Test
    fun `四个场景都能渲染且各自不同`() {
        scenePrompts.forEach { (scene, text) ->
            assertTrue("$scene 渲染为空", text.isNotBlank())
            assertFalse("$scene 有没闭合的占位符", text.contains("{{") || text.contains("{%"))
        }
        assertEquals(4, scenePrompts.values.toSet().size)
    }

    @Test
    fun `公共规则被四个场景全部继承`() {
        val shared = "只能使用用户提供的简历与 JD 原文"
        scenePrompts.forEach { (scene, text) ->
            assertTrue("$scene 丢了事实边界", text.contains(shared))
            assertTrue("$scene 丢了 JSON 字段说明", text.contains("resume_patch"))
        }
    }

    @Test
    fun `稳定前缀不随调用次数变化`() {
        val first = ScenePrompts.stable(Scene.COACH)
        repeat(5) { ScenePrompts.stable(Scene.BUDDY) }
        assertEquals(first, ScenePrompts.stable(Scene.COACH))
    }

    @Test
    fun `简历定制的三条保护都在`() {
        val prompt = Prompts.resumePatch()
        assertTrue("before 必须逐字，否则应用时匹配不到原文", prompt.contains("before 必须逐字来自主简历"))
        assertTrue("不得新增事实，否则事实锁会整条丢弃", prompt.contains("不得新增"))
        assertTrue("fact_ids 缺失就没法点回原始事实", prompt.contains("fact_ids"))
    }

    @Test
    fun `面试追问把用户回答原样插进模板`() {
        val answer = "我做过一个日活 20 万的社区项目"
        val prompt = Prompts.interviewNext(answer)
        assertTrue(prompt.contains(answer))
        assertFalse(prompt.contains("{{"))
    }

    @Test
    fun `复盘与摘要带上传入的正文`() {
        assertTrue(Prompts.interviewReview("问：介绍一下自己\n答：……").contains("问：介绍一下自己"))
        val summary = ConversationSummary.prompt(listOf(StoredMessage("user", "我想投后端岗位")))
        assertTrue(summary.contains("我想投后端岗位"))
        assertTrue("摘要必须禁止编造", summary.contains("不要新增事实"))
    }

    @Test
    fun `工具清单由规格表驱动`() {
        val text = ToolRegistry.instruction()
        listOf(
            ToolRegistry.PARSE_JD, ToolRegistry.ESTIMATE_COMMUTE, ToolRegistry.SCORE_JOB,
            ToolRegistry.TAILOR_RESUME, ToolRegistry.TRACK_APPLICATION,
        ).forEach { name ->
            assertTrue("工具清单缺 $name", text.contains(name))
        }
        assertTrue(text.contains("tool_call"))
        assertFalse("循环没渲染干净", text.contains("{%"))
    }

    @Test
    fun `上下文包裹标签成对且内容在里面`() {
        val header = ScenePrompts.CONTEXT_HEADER
        val footer = ScenePrompts.CONTEXT_FOOTER
        assertTrue(header.startsWith("<system-reminder>"))
        assertEquals("</system-reminder>", footer)
        assertTrue("要明确告诉模型这不是用户新消息", header.contains("不是用户新消息"))
    }

    @Test
    fun `截图识别模板字段名与解析器一致`() {
        val prompt = Prompts.jdOcr()
        listOf("salaryMinK", "salaryMaxK", "skills", "responsibilities", "jdText").forEach {
            assertTrue("字段 $it 不在模板里，模型会漏读", prompt.contains(it))
        }
    }

    @Test
    fun `模板文件缺失时报错信息指向目录`() {
        val error = runCatching { PromptTemplates.render("not_exists_template") }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("prompts/not_exists_template.tmpl"))
    }
}
