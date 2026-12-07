package com.rabbitc.jdassistance.ai

import com.rabbitc.jdassistance.ai.context.JobContext
import com.rabbitc.jdassistance.ai.context.OutMessage
import com.rabbitc.jdassistance.ai.context.ResumeSnippet
import com.rabbitc.jdassistance.ai.context.SceneBudget
import com.rabbitc.jdassistance.ai.context.SceneContext
import com.rabbitc.jdassistance.ai.context.StoredMessage
import com.rabbitc.jdassistance.ai.context.TokenEstimator
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.ai.prompt.ScenePrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上下文回归：省钱的四道闸必须全绿，改动组装逻辑时先跑这里。 */
class ContextRegressionTest {

    private fun turns(n: Int): List<StoredMessage> = buildList {
        repeat(n) {
            add(StoredMessage("user", "第 $it 轮问题：这个岗位怎么样？"))
            add(StoredMessage("assistant", "第 $it 轮回答：建议先看通勤和薪资匹配。"))
        }
    }

    @Test
    fun `system 稳定前缀不随动态内容变化`() {
        val a = SceneContext.assemble(Scene.COACH, emptyList(), currentText = "你好", job = null)
        val b = SceneContext.assemble(
            Scene.COACH, emptyList(), currentText = "你好",
            job = JobContext(title = "Android", company = "某公司"),
        )
        assertEquals(a.messages.first().content, b.messages.first().content)
        assertEquals(ScenePrompts.stable(Scene.COACH), a.messages.first().content)
    }

    @Test
    fun `只发完整轮_半截轮丢弃`() {
        val history = turns(2) + StoredMessage("user", "半截问题")
        val plan = SceneContext.assemble(Scene.COACH, history, currentText = "新问题")
        assertEquals(2, plan.includedTurns)
        assertFalse(plan.messages.any { it.content == "半截问题" })
    }

    @Test
    fun `孤儿 assistant 不进上下文`() {
        val history = listOf(StoredMessage("assistant", "孤立的回答"))
        val plan = SceneContext.assemble(Scene.COACH, history, currentText = "新问题")
        assertEquals(0, plan.includedTurns)
    }

    @Test
    fun `超预算按整轮淘汰_不拆轮`() {
        val tiny = SceneBudget(
            maxTurns = 2, maxTokens = 100_000, resumeChars = 0,
            jdChars = 0, dynamicChars = 0, historyChars = 40,
        )
        val plan = SceneContext.assemble(Scene.COACH, turns(5), currentText = "继续", budget = tiny)
        assertTrue(plan.includedTurns <= 2)
        assertTrue(plan.droppedTurns >= 3)
        val historyUsers = plan.messages.filter { it.content.contains("轮问题") }
        assertEquals(plan.includedTurns, historyUsers.size)
        assertTrue(historyUsers.all { it.content.contains("第") && it.content.contains("轮问题") })
    }

    @Test
    fun `动态快照在历史之后_当前消息之前`() {
        val plan = SceneContext.assemble(
            Scene.COACH, turns(1), currentText = "我该问什么",
            job = JobContext(title = "Android", skills = listOf("Kotlin")),
        )
        val userMessages = plan.messages.filter { it.role == "user" }
        assertTrue(userMessages.any { it.content.contains(ScenePrompts.CONTEXT_HEADER) })
        assertTrue(userMessages.last().content == "我该问什么")
    }

    @Test
    fun `历史图片只留占位_只有当前轮带图片`() {
        val history = listOf(
            StoredMessage("user", "看这张 JD", "[图片]"),
            StoredMessage("assistant", "已收到"),
        )
        val plan = SceneContext.assemble(
            Scene.COACH, history, currentText = "再看看", currentImages = listOf("data:image/png;base64,AAA"),
        )
        assertTrue(plan.messages.any { it.content == "看这张 JD\n[图片]" })
        assertEquals(1, plan.messages.count { it.images.isNotEmpty() })
        assertEquals(1, plan.messages.last().images.size)
    }

    @Test
    fun `简历与JD只带摘要不全量_超长输入被截断`() {
        val longJd = "x".repeat(100_000)
        val longResume = "负责某项目".repeat(1000)
        val plan = SceneContext.assemble(
            Scene.COACH, emptyList(), currentText = "说说建议",
            job = JobContext(title = longJd, skills = List(200) { "技能$it" }),
            resumeSnippets = listOf(ResumeSnippet("项目经历", longResume)),
        )
        val dynamic = plan.messages.first { it.content.contains(ScenePrompts.CONTEXT_HEADER) }.content
        assertTrue(dynamic.length < 3000)
        assertTrue(dynamic.contains("当前岗位"))
    }

    @Test
    fun `后台任务走独立小预算且不读历史`() {
        val budget = SceneBudget.forScene(Scene.BACKGROUND)
        val plan = SceneContext.assemble(
            Scene.BACKGROUND, turns(10), currentText = "总结这轮沟通", budget = budget,
        )
        assertEquals(0, plan.includedTurns)
        assertTrue(plan.estimatedTokens < 2500)
    }

    @Test
    fun `token 估算中文按字英文按四字符`() {
        assertEquals(5, TokenEstimator.estimate("你好世界啊") - 4)
        assertTrue(TokenEstimator.estimate("a".repeat(400)) >= 104)
    }

    @Test
    fun `一次性背景只出现在本次请求`() {
        val a = SceneContext.assemble(Scene.COACH, emptyList(), currentText = "继续", extraContext = "转发来的背景")
        val b = SceneContext.assemble(Scene.COACH, emptyList(), currentText = "继续")
        assertTrue(a.messages.any { it.content == "转发来的背景" })
        assertFalse(b.messages.any { it.content == "转发来的背景" })
    }
}
