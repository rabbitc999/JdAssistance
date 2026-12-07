package com.rabbitc.jdassistance.domain

import com.rabbitc.jdassistance.ai.reply.JsonReply
import com.rabbitc.jdassistance.domain.jd.JdFields
import com.rabbitc.jdassistance.domain.jd.JdParser
import com.rabbitc.jdassistance.domain.pipeline.ApplicationStateMachine
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.domain.resume.ResumeFactLock
import com.rabbitc.jdassistance.domain.resume.ResumePatch
import com.rabbitc.jdassistance.domain.score.JobScorer
import com.rabbitc.jdassistance.domain.score.ScoreInput
import com.rabbitc.jdassistance.domain.score.ScoreWeights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTest {

    @Test
    fun `JD 解析薪资城市经验与技能`() {
        val text = """
            高级 Android 工程师
            深圳 南山区 20-35K·14薪
            3-5年 本科
            熟悉 Kotlin、Java，负责音视频模块开发
        """.trimIndent()
        val f = JdParser.parse(text)
        assertEquals(20, f.salaryMinK)
        assertEquals(35, f.salaryMaxK)
        assertEquals(14, f.salaryMonths)
        assertEquals("深圳", f.city)
        assertEquals("3-5年", f.experience)
        assertTrue(f.skills.contains("Kotlin"))
        assertTrue(f.responsibilities.isNotEmpty())
    }

    @Test
    fun `字段缺失标记确认不硬猜`() {
        val f = JdParser.parse("招人，待遇面议")
        assertTrue(f.needsConfirm.contains("城市"))
        assertTrue(f.needsConfirm.contains("薪资"))
        assertEquals(0, f.salaryMinK)
    }

    @Test
    fun `AI 合并只覆盖非空字段且冲突标记`() {
        val local = JdParser.parse("Android 20-30K 深圳")
        val ai = JdFields(title = "高级 Android", salaryMinK = 50, salaryMaxK = 10, city = "")
        val merged = JdParser.merge(local, ai)
        assertEquals("高级 Android", merged.title)
        assertEquals("深圳", merged.city)
        assertTrue(merged.needsConfirm.contains("薪资区间冲突"))
    }

    @Test
    fun `评分为100分制且分项可解释`() {
        val result = JobScorer.score(
            ScoreInput(
                fields = JdParser.parse("Android 20-30K 深圳 Kotlin"),
                commuteMinutes = 35, commuteMaxMinutes = 60,
                expectedMinK = 20, expectedMaxK = 30, yearsExperience = 3,
                skills = listOf("Kotlin", "Java"),
            ),
        )
        assertEquals(100, result.items.sumOf { it.weight })
        assertTrue(result.total in 0..100)
        assertTrue(result.items.all { it.reason.isNotBlank() })
        assertTrue(result.explanation.isNotBlank())
    }

    @Test
    fun `通勤超时产生风险项`() {
        val result = JobScorer.score(
            ScoreInput(
                fields = JdParser.parse("20-30K"), commuteMinutes = 120,
                commuteMaxMinutes = 45, expectedMinK = 20, expectedMaxK = 30,
                yearsExperience = 3,
            ),
        )
        assertTrue(result.risks.any { it.contains("超过") })
    }

    @Test
    fun `状态机拒绝非法流转`() {
        assertEquals(Stage.READY, ApplicationStateMachine.next(Stage.SAVED, PipelineEvent.EVALUATE))
        assertEquals(Stage.APPLIED, ApplicationStateMachine.next(Stage.READY, PipelineEvent.APPLY))
        assertEquals(null, ApplicationStateMachine.next(Stage.SAVED, PipelineEvent.OFFER))
        assertEquals(null, ApplicationStateMachine.next(Stage.ARCHIVED, PipelineEvent.APPLY))
    }

    @Test
    fun `事实锁挡住新增数字与证书`() {
        val resume = "工作经历\n深圳某某科技有限公司\n负责推送系统，日活 100 万"
        val bad = ResumePatch("项目经历", "负责推送系统", "负责推送系统，日活 500 万，持有 PMP 证书", "测试违规改写")
        val violations = ResumeFactLock.validate(listOf(bad), resume)
        assertTrue(violations.any { it.contains("新增了数字") })
        assertTrue(violations.any { it.contains("新增了证书") })
    }

    @Test
    fun `事实锁允许只调整语序不新增事实`() {
        val resume = "工作经历\n深圳某某科技有限公司\n负责推送系统，日活 100 万"
        val good = ResumePatch("项目经历", "负责推送系统，日活 100 万", "负责日活 100 万的推送系统", "测试语序调整")
        assertTrue(ResumeFactLock.validate(listOf(good), resume).isEmpty())
    }

    @Test
    fun `JSON 解析容错代码围栏与前后解释`() {
        val raw = "好的，结果如下：\n```json\n{\"text\":\"建议你投\",\"score\":{\"total\":72}}\n```\n希望有帮助"
        val reply = JsonReply.parse(raw)
        assertEquals("建议你投", reply.text)
        assertEquals(72, reply.score?.total)
    }

    @Test
    fun `JSON 截断时修复或回退纯文本不崩溃`() {
        val truncated = "{\"text\":\"我已经完成分析，结论是\""
        val reply = JsonReply.parse(truncated)
        assertFalse(reply.text.isBlank())
    }

    @Test
    fun `权重版本默认100分`() {
        assertEquals(100, ScoreWeights().commute + ScoreWeights().salary +
            ScoreWeights().match + ScoreWeights().growth + ScoreWeights().risk)
    }
}
