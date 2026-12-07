package com.rabbitc.jdassistance.domain

import com.rabbitc.jdassistance.ai.reply.JsonReply
import com.rabbitc.jdassistance.domain.commute.MetroEdge
import com.rabbitc.jdassistance.domain.commute.MetroNetwork
import com.rabbitc.jdassistance.domain.commute.MetroPlaces
import com.rabbitc.jdassistance.domain.commute.MetroRouter
import com.rabbitc.jdassistance.domain.pipeline.CadenceEvent
import com.rabbitc.jdassistance.domain.pipeline.CadenceJob
import com.rabbitc.jdassistance.domain.pipeline.JobCadence
import com.rabbitc.jdassistance.domain.pipeline.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本轮修复：裸 questions 数组、站名边界、线网里程、面试阶段驱动周报。 */
class MetroAndInterviewFlowTest {

    @Test
    fun `裸questions数组能拿到题目`() {
        val reply = JsonReply.parse("""["介绍一下你自己","为什么选我们公司"]""")
        assertEquals(2, reply.questions.size)
        assertEquals("介绍一下你自己", reply.questions.first().q)
        assertEquals("为什么选我们公司", reply.questions[1].q)
    }

    @Test
    fun `裸questions对象数组也能拿到题目`() {
        val reply = JsonReply.parse("""[{"q":"讲讲最近做的一个项目","good_answer_hint":"真实经历"}]""")
        assertEquals("讲讲最近做的一个项目", reply.questions.first().q)
        assertEquals("真实经历", reply.questions.first().goodAnswerHint)
    }

    @Test
    fun `行政区名不会误匹配成同名地铁站`() {
        val net = MetroNetwork(
            city = "深圳",
            stations = mapOf(
                "南山" to listOf(113.92, 22.52),
                "后海" to listOf(113.94, 22.52),
                "应人石" to listOf(113.92, 22.65),
            ),
        )
        assertNull(MetroPlaces.matchStation(net, "深圳市南山区"))
        assertEquals("后海", MetroPlaces.matchStation(net, "南山区后海")?.station)
        assertEquals("后海", MetroPlaces.matchStation(net, "后海站")?.station)
        assertEquals("应人石", MetroPlaces.matchStation(net, "应人石")?.station)
    }

    @Test
    fun `固定线网应人石到后海按真实站数与里程计算`() {
        // 13 号线应人石→后海 9 站，里程约 13.9km（a.next 修正后）
        val names = listOf("应人石", "百旺", "留仙洞", "石鼓", "高新北", "高新中", "深大", "粤海门", "科苑", "后海")
        val km = listOf(2.913, 4.852, 0.783, 1.010, 1.051, 0.589, 0.652, 1.013, 1.013)
        val edges = names.zipWithNext().zip(km).map { (pair, d) ->
            MetroEdge(pair.first, pair.second, d, "13号线")
        }
        val net = MetroNetwork(city = "深圳", edges = edges, entrySeconds = 120, dwellSeconds = 45)
        val leg = MetroRouter.leg(net, "应人石", "后海")
        assertTrue(leg.found)
        assertEquals(9, leg.stationCount)
        assertEquals(0, leg.transfers)
        assertTrue(leg.km > 12.0 && leg.km < 16.0)
        assertTrue(leg.minutes > 25 && leg.minutes < 45)
    }

    @Test
    fun `面试阶段事件计入本周面试统计`() {
        val now = System.currentTimeMillis()
        val report = JobCadence.weekly(
            jobs = listOf(CadenceJob(now)),
            events = listOf(CadenceEvent(Stage.INTERVIEW.name, now)),
            now = now,
        )
        assertEquals(1, report.interviews)
        assertEquals(1, report.imported)
    }
}
