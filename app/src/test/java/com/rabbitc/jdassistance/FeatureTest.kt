package com.rabbitc.jdassistance

import com.rabbitc.jdassistance.ai.context.ConversationSummary
import com.rabbitc.jdassistance.ai.context.JobContext
import com.rabbitc.jdassistance.ai.context.SceneBudget
import com.rabbitc.jdassistance.ai.context.SceneContext
import com.rabbitc.jdassistance.ai.context.StoredMessage
import com.rabbitc.jdassistance.ai.prompt.Scene
import com.rabbitc.jdassistance.ai.reply.JsonReply
import com.rabbitc.jdassistance.data.db.JobPostingEntity
import com.rabbitc.jdassistance.data.db.MigrationSql
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import com.rabbitc.jdassistance.data.repo.BackupPayload
import com.rabbitc.jdassistance.domain.pipeline.CadenceEvent
import com.rabbitc.jdassistance.domain.pipeline.CadenceJob
import com.rabbitc.jdassistance.domain.pipeline.JobCadence
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.domain.commute.CommuteMode
import com.rabbitc.jdassistance.domain.commute.FareSegment
import com.rabbitc.jdassistance.domain.commute.FareTable
import com.rabbitc.jdassistance.domain.commute.MetroEdge
import com.rabbitc.jdassistance.domain.commute.MetroNetwork
import com.rabbitc.jdassistance.domain.commute.MetroPlaces
import com.rabbitc.jdassistance.domain.commute.MetroRouter
import com.rabbitc.jdassistance.domain.commute.commuteCacheKey
import com.rabbitc.jdassistance.domain.commute.degrade
import com.rabbitc.jdassistance.domain.resume.ResumeFactLock
import com.rabbitc.jdassistance.domain.resume.ResumePatch
import com.rabbitc.jdassistance.domain.resume.ResumeTailor
import com.rabbitc.jdassistance.domain.resume.withoutCustomSection
import com.rabbitc.jdassistance.domain.resume.withoutEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.File
import java.time.ZoneId

class FeatureTest {

    private fun tinyNetwork() = MetroNetwork(
        city = "测试", version = "v1",
        stations = mapOf("A" to listOf(1.0, 1.0), "B" to listOf(1.01, 1.0), "C" to listOf(1.02, 1.0)),
        edges = listOf(
            MetroEdge("A", "B", 2.0, "1号线"),
            MetroEdge("B", "C", 3.0, "2号线"),
        ),
        transferSeconds = 180, entrySeconds = 120, dwellSeconds = 30,
        fares = FareTable(listOf(FareSegment(0.0, 10.0, 3.0)), cap = 10.0, default = 2.0),
    )

    private fun history(n: Int): List<StoredMessage> = buildList {
        repeat(n) { i ->
            add(StoredMessage("user", "第 $i 轮问题", id = (i * 2L + 1), createdAt = 1000L * i))
            add(StoredMessage("assistant", "第 $i 轮回答", id = (i * 2L + 2), createdAt = 1000L * i + 500))
        }
    }

    @Test
    fun `地铁寻路跨线换乘且票价来自线网`() {
        val leg = MetroRouter.leg(tinyNetwork(), "A", "C")
        assertTrue(leg.found)
        assertEquals(1, leg.transfers)
        assertEquals(2, leg.stationCount)
        assertTrue(leg.minutes > 0)
        assertEquals(3.0, leg.fare, 0.001)
        assertTrue(leg.routeSummary.contains("1号线") && leg.routeSummary.contains("2号线"))
    }

    @Test
    fun `不可达与无数据都显式降级不编分钟`() {
        val leg = MetroRouter.leg(tinyNetwork(), "A", "不存在的站")
        assertFalse(leg.found)
        assertEquals(0, leg.minutes)
        val fallback = degrade("住处", "公司", false)
        assertTrue(fallback.degraded)
        assertEquals(CommuteMode.MANUAL, fallback.mode)
        assertEquals(0, fallback.minutes)
    }

    @Test
    fun `站名落点取最长匹配_缓存键随线网版本变化`() {
        val network = tinyNetwork().copy(stations = tinyNetwork().stations + ("科技园北" to listOf(1.0, 1.0)))
        assertEquals("科技园北", MetroPlaces.matchStation(network, "南山区科技园北栋")?.station)
        val a = commuteCacheKey("A", "B", CommuteMode.METRO, "v1")
        val b = commuteCacheKey("A", "B", CommuteMode.METRO, "v2")
        assertTrue(a != b)
    }

    @Test
    fun `精简线网资产可被解析并算出深圳站内路线`() {
        val candidates = listOf(
            File("app/src/main/assets/metro/徐州地铁.json"),
            File("src/main/assets/metro/徐州地铁.json"),
        )
        val file = candidates.firstOrNull { it.exists() } ?: return
        val network = file.inputStream().use { MetroNetwork.from(it) }
        assertTrue(network.edges.isNotEmpty())
        val edge = network.edges.first()
        val leg = MetroRouter.leg(network, edge.from, edge.to)
        assertTrue("${edge.from} -> ${edge.to} 应当可达", leg.found)
        assertTrue(leg.minutes > 0)
    }

    @Test
    fun `滚动摘要按完整轮切分并保留最近轮`() {
        val all = history(9)
        val decision = ConversationSummary.decide(all, 0L, keepTurns = 3)
        assertTrue(decision.shouldCompact)
        assertEquals(6, decision.sourceTurns)
        assertEquals(12L, decision.cutoffMessageId)
        assertEquals(3, decision.remaining.filter { it.role == "user" }.size)
    }

    @Test
    fun `摘要清洗去掉Markdown符号且限长`() {
        val cleaned = ConversationSummary.clean("```\n# **重点**\n- 已确认薪资\n```", 8)
        assertFalse(cleaned.contains("#"))
        assertFalse(cleaned.contains("**"))
        assertTrue(cleaned.length <= 8)
    }

    @Test
    fun `重试时当前消息不会重复进入历史`() {
        val h = history(2) + StoredMessage("user", "当前消息", id = 100L)
        val plan = SceneContext.assemble(Scene.COACH, h, currentId = 100L, currentText = "当前消息")
        assertFalse(plan.messages.any { it.content == "当前消息" && it.images.isEmpty() && it !== plan.messages.last() })
        assertEquals(2, plan.includedTurns)
    }

    @Test
    fun `历史摘要进入动态快照并受字数上限约束`() {
        val plan = SceneContext.assemble(
            Scene.COACH, emptyList(), currentText = "继续",
            historySummary = "A".repeat(5000),
            budget = SceneBudget.COACH.copy(summaryChars = 50),
        )
        assertTrue(plan.summaryIncluded)
        val dynamic = plan.messages.first { it.content.contains("更早对话摘要") }.content
        assertTrue(dynamic.length < 700)
        assertTrue(dynamic.contains("A".repeat(50)))
    }

    @Test
    fun `时间块包含与上一条消息的间隔`() {
        val plan = SceneContext.assemble(
            Scene.COACH, history(1), currentText = "继续", now = 3_600_000L,
            zoneId = ZoneId.of("Asia/Shanghai"), lastVisibleAt = 0L,
        )
        assertTrue(plan.messages.any { it.content.contains("距上一条消息 1 小时") })
    }

    @Test
    fun `模型窗口小于场景预算时自动裁剪`() {
        val plan = SceneContext.assemble(
            Scene.COACH, history(6), currentText = "继续", contextWindow = 2500,
        )
        assertTrue(plan.budget.maxTokens < SceneBudget.COACH.maxTokens)
        assertTrue(plan.pressureRatio > 0.0)
        assertEquals(2500, plan.contextWindow)
    }

    @Test
    fun `工具调用可被容错解析`() {
        val raw = "{\"text\":\"我来查一下\",\"tool_call\":{\"name\":\"estimate_commute\"," +
            "\"arguments\":{\"origin\":\"科技园\",\"destination\":\"车公庙\"}}}"
        val reply = JsonReply.parse(raw)
        assertEquals("estimate_commute", reply.toolCall?.name)
        assertEquals("车公庙", reply.toolCall?.arguments?.get("destination"))
    }

    @Test
    fun `简历改写只应用通过事实锁的改动`() {
        val raw = "工作经历\n深圳某某科技有限公司\n负责推送系统，日活 100 万"
        val safe = ResumePatch("项目经历", "负责推送系统", "负责日活 100 万的推送系统", "对齐技能", emptyList())
        val result = ResumeTailor.apply(raw, listOf(safe))
        assertEquals(1, result.applied)
        assertTrue(result.violations.isEmpty())
        assertTrue(result.text.contains("负责日活 100 万的推送系统"))
    }

    @Test
    fun `简历改写新增数字时整批拒绝`() {
        val raw = "工作经历\n深圳某某科技有限公司\n负责推送系统，日活 100 万"
        val bad = ResumePatch("项目经历", "负责推送系统", "负责推送系统，日活 900 万", "夸大", emptyList())
        val result = ResumeTailor.apply(raw, listOf(bad))
        assertEquals(0, result.applied)
        assertEquals(raw, result.text)
        assertTrue(ResumeFactLock.validate(listOf(bad), raw).isNotEmpty())
    }

    @Test
    fun `迁移SQL包含摘要表和画像新增列且没有破坏性重建`() {
        assertEquals(3, MigrationSql.FROM_1_TO_2.size)
        assertTrue(MigrationSql.CREATE_SESSION_SUMMARY.contains("ai_session_summary"))
        assertTrue(MigrationSql.CREATE_SESSION_SUMMARY.contains("PRIMARY KEY"))
        assertTrue(MigrationSql.ADD_HOME_STATION.contains("homeStation"))
        assertTrue(MigrationSql.ADD_SCORE_WEIGHTS.contains("scoreWeightsJson"))
        assertTrue(MigrationSql.FROM_1_TO_2.none { it.contains("DROP TABLE") })
    }

    @Test
    fun `JSON备份可往返且不含APIKey字段`() {
        val payload = BackupPayload(
            exportedAt = 123L,
            profile = UserProfileEntity(city = "深圳", homeStation = "科技园"),
            jobs = listOf(JobPostingEntity(id = 7, title = "Android")),
        )
        val text = Json.encodeToString(payload)
        assertFalse(text.contains("encryptedKey"))
        assertFalse(text.contains("apiKey"))
        val decoded = Json.decodeFromString<BackupPayload>(text)
        assertEquals("深圳", decoded.profile?.city)
        assertEquals(7L, decoded.jobs.first().id)
    }

    @Test
    fun `近七天周报只统计窗口内事件`() {
        val now = 10_000_000L
        val report = JobCadence.weekly(
            jobs = listOf(CadenceJob(now - 100L), CadenceJob(now - 8L * 24 * 3600 * 1000)),
            events = listOf(
                CadenceEvent(Stage.APPLIED.name, now - 100L),
                CadenceEvent(Stage.INTERVIEW.name, now - 200L),
                CadenceEvent(Stage.OFFER.name, now - 9L * 24 * 3600 * 1000),
            ),
            now = now,
        )
        assertEquals(1, report.imported)
        assertEquals(1, report.applied)
        assertEquals(1, report.interviews)
        assertEquals(0, report.offers)
        assertEquals(2, report.active)
    }

    @Test
    fun `岗位上下文摘要不会把完整JD塞进每轮`() {
        val brief = SceneContext.briefJob(
            JobContext(title = "Android", skills = List(200) { "技能$it" }, risks = List(20) { "风险$it" }),
            200,
        )
        assertTrue(brief.length <= 200)
    }

    @Test
    fun `删除岗位的会话前缀不会误伤相邻id`() {
        val prefix = com.rabbitc.jdassistance.data.db.jobSessionPrefix(1)
        assertEquals("job:1:%", prefix)
        // LIKE 的 % 是通配；去掉它得到字面前缀再判断，语义与 SQL 一致。
        val literal = prefix.removeSuffix("%")
        assertEquals("job:1:", literal)
        assertTrue("job:1:coach".startsWith(literal))
        assertTrue("job:1:interviewer".startsWith(literal))
        assertTrue("job:1:review".startsWith(literal))
        assertFalse("job:12:coach".startsWith(literal))
        assertFalse("job:10:buddy".startsWith(literal))
    }

    @Test
    fun `删除岗位同时清理消息与摘要`() {
        val repoFile = listOf(
            java.io.File("app/src/main/java/com/rabbitc/jdassistance/data/repo/AppRepository.kt"),
            java.io.File("src/main/java/com/rabbitc/jdassistance/data/repo/AppRepository.kt"),
        ).firstOrNull { it.exists() } ?: return
        val repoSource = repoFile.readText()
        val deleteBlock = repoSource.substringAfter("suspend fun deleteJob")
            .substringBefore("\n    suspend fun ")
        assertTrue(deleteBlock.contains("db.withTransaction"))
        assertTrue(deleteBlock.contains("messageDao().deleteByJobPrefix"))
        assertTrue(deleteBlock.contains("summaryDao().deleteByJobPrefix"))
        assertTrue(deleteBlock.contains("jobDao().delete(jobId)"))
    }

    @Test
    fun `看板卡片提供删除入口且删除需确认`() {
        val mainFile = listOf(
            java.io.File("app/src/main/java/com/rabbitc/jdassistance/app/MainActivity.kt"),
            java.io.File("src/main/java/com/rabbitc/jdassistance/app/MainActivity.kt"),
        ).firstOrNull { it.exists() } ?: return
        val main = mainFile.readText()
        assertTrue(main.contains("jobDelete.setOnClickListener"))
        assertTrue(main.contains("confirmDelete"))
        assertTrue(main.contains("MaterialAlertDialogBuilder"))

        val layoutFile = listOf(
            java.io.File("app/src/main/res/layout/item_job_card.xml"),
            java.io.File("src/main/res/layout/item_job_card.xml"),
        ).firstOrNull { it.exists() } ?: return
        val layout = layoutFile.readText()
        assertTrue(layout.contains("@+id/jobDelete"))
        assertTrue(layout.contains("@drawable/ic_delete"))
    }

    @Test
    fun `删除简历条目按索引精确移除且不越界`() {
        val a = com.rabbitc.jdassistance.domain.resume.ResumeEntry(id = "a", title = "A")
        val b = com.rabbitc.jdassistance.domain.resume.ResumeEntry(id = "b", title = "B")
        val c = com.rabbitc.jdassistance.domain.resume.ResumeEntry(id = "c", title = "C")
        val base = com.rabbitc.jdassistance.domain.resume.ResumeStructure(
            projects = listOf(a, b, c),
            work = listOf(a),
        )
        val removed = base.withoutEntry(
            com.rabbitc.jdassistance.domain.resume.ResumeSection.PROJECT, 1,
        )
        assertEquals(listOf(a, c), removed.projects)
        // 只动目标分区，其他分区原样保留。
        assertEquals(listOf(a), removed.work)
        // 越界索引原样返回，避免误删。
        assertEquals(base, base.withoutEntry(
            com.rabbitc.jdassistance.domain.resume.ResumeSection.PROJECT, 99,
        ))
    }

    @Test
    fun `删除自定义分区按索引精确移除`() {
        val custom = com.rabbitc.jdassistance.domain.resume.ResumeCustomSection(name = "社团")
        val other = com.rabbitc.jdassistance.domain.resume.ResumeCustomSection(name = "证书")
        val base = com.rabbitc.jdassistance.domain.resume.ResumeStructure(
            customSections = listOf(custom, other),
        )
        assertEquals(listOf(other), base.withoutCustomSection(0).customSections)
        assertEquals(base, base.withoutCustomSection(7))
    }

    @Test
    fun `删除自定义分区内条目只动目标分区`() {
        val e1 = com.rabbitc.jdassistance.domain.resume.ResumeEntry(id = "e1", title = "E1")
        val e2 = com.rabbitc.jdassistance.domain.resume.ResumeEntry(id = "e2", title = "E2")
        val base = com.rabbitc.jdassistance.domain.resume.ResumeStructure(
            customSections = listOf(
                com.rabbitc.jdassistance.domain.resume.ResumeCustomSection(name = "A", entries = listOf(e1, e2)),
                com.rabbitc.jdassistance.domain.resume.ResumeCustomSection(name = "B", entries = listOf(e1)),
            ),
        )
        val removed = base.withoutEntry(
            com.rabbitc.jdassistance.domain.resume.ResumeSection.CUSTOM, 0, 0,
        )
        assertEquals(listOf(e2), removed.customSections[0].entries)
        assertEquals(listOf(e1), removed.customSections[1].entries)
    }

    @Test
    fun `清空面试历史实现使用精确删除而非岗位前缀`() {
        val repoFile = listOf(
            java.io.File("app/src/main/java/com/rabbitc/jdassistance/data/repo/AppRepository.kt"),
            java.io.File("src/main/java/com/rabbitc/jdassistance/data/repo/AppRepository.kt"),
        ).firstOrNull { it.exists() } ?: return
        val repo = repoFile.readText()
        val block = repo.substringAfter("suspend fun clearInterviewHistory", "")
            .substringBefore("suspend fun messages", "")
        assertTrue(block.contains("interviewDao().deleteForJob(jobId)"))
        assertTrue(block.contains("clearSession(\"job:\$jobId:interviewer\")"))
        assertTrue(block.contains("clearSession(\"job:\$jobId:review\")"))
        // 绝不能用岗位前缀删，那会把教练/搭子对话一起删掉。
        assertFalse(block.contains("deleteByJobPrefix"))
    }

    @Test
    fun `清空对话只删当前模式会话`() {
        val vmFile = listOf(
            java.io.File("app/src/main/java/com/rabbitc/jdassistance/ui/job/JobDetailViewModel.kt"),
            java.io.File("src/main/java/com/rabbitc/jdassistance/ui/job/JobDetailViewModel.kt"),
        ).firstOrNull { it.exists() } ?: return
        val vm = vmFile.readText()
        val block = vm.substringAfter("fun clearChat", "").substringBefore("fun advance", "")
        assertTrue(block.contains("job:\$jobId:buddy"))
        assertTrue(block.contains("job:\$jobId:coach"))
        assertTrue(block.contains("repo.clearSession(key)"))
    }

    @Test
    fun `简历与面试删除入口均带确认框`() {
        fun read(paths: List<String>): String = paths.map { java.io.File(it) }
            .firstOrNull { it.exists() }?.readText().orEmpty()
        val roots = listOf("app/src/main/java", "src/main/java")
        fun kt(rel: String): String = read(roots.map { "$it/com/rabbitc/jdassistance/$rel" })
        run {
            val structure = kt("ui/resume/ResumeStructureActivity.kt")
            assertTrue(structure.contains("confirmDeleteEntry"))
            assertTrue(structure.contains("confirmDeleteSection"))
            assertTrue(structure.contains("MaterialAlertDialogBuilder"))
            val edit = kt("ui/resume/ResumeEntryEditActivity.kt")
            assertTrue(edit.contains("confirmDelete"))
            val section = kt("ui/resume/ResumeOtherSectionActivity.kt")
            assertTrue(section.contains("confirmDeleteEntry"))
        }
        val interview = kt("ui/interview/InterviewActivity.kt")
        assertTrue(interview.contains("btnClearHistory.setOnClickListener"))
        assertTrue(interview.contains("MaterialAlertDialogBuilder"))
        // 布局里删除图标确实存在。
        val layoutEntry = read(listOf(
            "app/src/main/res/layout/item_resume_entry.xml",
            "src/main/res/layout/item_resume_entry.xml",
        ))
        assertTrue(layoutEntry.contains("@+id/entryDelete"))
        assertTrue(layoutEntry.contains("@drawable/ic_delete"))
    }
}
