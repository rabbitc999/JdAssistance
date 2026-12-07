package com.rabbitc.jdassistance.domain

import com.rabbitc.jdassistance.data.repo.AmapGeoClient
import com.rabbitc.jdassistance.data.repo.CommuteSettings
import com.rabbitc.jdassistance.domain.resume.ResumeCustomSection
import com.rabbitc.jdassistance.domain.resume.ResumeEntry
import com.rabbitc.jdassistance.domain.resume.ResumeImport
import com.rabbitc.jdassistance.domain.resume.ResumeRenderer
import com.rabbitc.jdassistance.domain.resume.ResumeSection
import com.rabbitc.jdassistance.domain.resume.ResumeStructure
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 新增的结构化简历 / 高德兜底：只测确定性和不触网的分支。 */
class ResumeAndCommuteTest {

    private val sample = ResumeStructure(
        name = "张三",
        intention = "Android 工程师",
        city = "深圳",
        phone = "13800000000",
        strengths = listOf("熟悉 Kotlin"),
        projects = listOf(
            ResumeEntry(
                title = "项目A", role = "负责客户端", period = "2023-01 - 2024-01",
                detail = "提升首屏 20%", tags = "Kotlin、Compose",
            ),
        ),
        work = listOf(
            ResumeEntry(title = "公司B", role = "Android", period = "2024-01 - 至今", detail = "负责模块"),
        ),
        school = listOf(
            ResumeEntry(title = "大学C", role = "计算机", period = "2018-09 - 2022-06"),
        ),
    )

    @Test
    fun `结构渲染保留所有事实并产出可导出的分区`() {
        val md = ResumeRenderer.render(sample)
        assertTrue(md.startsWith("# 张三"))
        assertTrue(md.contains("intention: Android 工程师 | city: 深圳 | phone: 13800000000"))
        assertTrue(md.contains("## 个人优势"))
        assertTrue(md.contains("- 熟悉 Kotlin"))
        assertTrue(md.contains("## 项目经历"))
        assertTrue(md.contains("### 项目A | 2023-01 | 2024-01"))
        assertTrue(md.contains("- 提升首屏 20%"))
        assertTrue(md.contains("**技术栈** Kotlin、Compose"))
        assertTrue(md.contains("## 工作经历"))
        assertTrue(md.contains("## 教育经历"))
    }

    @Test
    fun `结构JSON往返且坏文件退空`() {
        val back = ResumeStructure.from(ResumeStructure.toJson(sample))
        assertEquals(sample, back)
        assertEquals(ResumeStructure.EMPTY, ResumeStructure.from("坏掉的 json"))
        assertEquals(ResumeStructure.EMPTY, ResumeStructure.from("{}"))
    }

    @Test
    fun `时间段拆分兼容至今与空段`() {
        assertEquals("2022-01" to "2024-06", ResumeRenderer.splitPeriod("2022-01 - 2024-06"))
        assertEquals("2022年09月" to "至今", ResumeRenderer.splitPeriod("2022年09月-至今"))
        assertEquals("2023-01" to "2024-01", ResumeRenderer.splitPeriod("2023-01 - 2024-01"))
        assertEquals("" to "", ResumeRenderer.splitPeriod(""))
        assertEquals("2022-01 - 至今", ResumeRenderer.periodOf("2022-01", "至今"))
    }

    @Test
    fun `自定义经历分区按名称渲染且排在固定分区之后`() {
        val s = sample.copy(
            customSections = listOf(
                ResumeCustomSection(
                    "社团经历",
                    listOf(
                        ResumeEntry(
                            title = "学生会", role = "干事", period = "2021-09 - 2022-06",
                            detail = "组织迎新\n负责宣传", tags = "策划",
                        ),
                    ),
                ),
                ResumeCustomSection(
                    "志愿者经历",
                    listOf(ResumeEntry(title = "社区志愿", period = "2023-05", detail = "累计 40 小时")),
                ),
            ),
        )
        val md = ResumeRenderer.render(s)
        assertTrue(md.contains("## 社团经历"))
        assertTrue(md.contains("### 学生会 | 2021-09 | 2022-06"))
        assertTrue(md.contains("- **角色 / 职责** 干事"))
        assertTrue(md.contains("- 组织迎新"))
        assertTrue(md.contains("- 负责宣传"))
        assertTrue(md.contains("- **标签** 策划"))
        assertTrue(md.contains("## 志愿者经历"))
        assertTrue(md.contains("### 社区志愿 | 2023-05 | "))
        assertTrue(md.indexOf("## 项目经历") < md.indexOf("## 社团经历"))
    }

    @Test
    fun `空名与没条目的自定义分区不进入主稿`() {
        val s = sample.copy(
            customSections = listOf(
                ResumeCustomSection("", listOf(ResumeEntry(title = "不该出现"))),
                ResumeCustomSection("空分区", emptyList()),
                ResumeCustomSection("有内容", listOf(ResumeEntry(title = "留下"))),
            ),
        )
        val md = ResumeRenderer.render(s)
        assertFalse(md.contains("不该出现"))
        assertFalse(md.contains("## 空分区"))
        assertTrue(md.contains("## 有内容"))
    }

    @Test
    fun `同名分区合并条目并保留首次顺序`() {
        val normalized = ResumeRenderer.normalizeCustomSections(
            listOf(
                ResumeCustomSection("社团经历", listOf(ResumeEntry(title = "A"))),
                ResumeCustomSection("证书", listOf(ResumeEntry(title = "C"))),
                ResumeCustomSection("社团经历", listOf(ResumeEntry(title = "B"))),
            ),
        )
        assertEquals(listOf("社团经历", "证书"), normalized.map { it.name })
        assertEquals(listOf("A", "B"), normalized[0].entries.map { it.title })
    }

    @Test
    fun `分区名换行被压平且自定义分区可JSON往返`() {
        val flat = ResumeRenderer.normalizeCustomSections(
            listOf(ResumeCustomSection("社\n团经历", listOf(ResumeEntry(title = "A")))),
        )
        assertEquals("社 团经历", flat.single().name)

        val withCustom = sample.copy(
            customSections = listOf(
                ResumeCustomSection("志愿者经历", listOf(ResumeEntry(title = "社区", detail = "40 小时"))),
            ),
        )
        assertEquals(withCustom, ResumeStructure.from(ResumeStructure.toJson(withCustom)))
        assertEquals(ResumeSection.CUSTOM, ResumeSection.from("CUSTOM"))
        assertTrue(ResumeSection.presetNames.contains("志愿者经历"))
    }

    @Test
    fun `结构化简历导入兼容纯结构与备份格式并拒绝坏数据`() {
        val pure = ResumeStructure.toJson(sample)
        assertEquals(sample, ResumeImport.parse(pure))

        val codec = Json { ignoreUnknownKeys = true }
        val wrapped = "{\"format\":\"jdassistance-backup\",\"resume\":{\"structuredJson\":${codec.encodeToString(pure)}}}"
        assertEquals(sample, ResumeImport.parse(wrapped))

        assertNull(ResumeImport.parse("坏掉的 { json"))
        assertNull(ResumeImport.parse(null))
        assertNull(ResumeImport.parse(ResumeStructure.toJson(ResumeStructure.EMPTY)))
    }

    @Test
    fun `没有Key或空地址时高德解析直接返回null不触网`() {
        val client = AmapGeoClient()
        assertNull(client.resolve("深圳市科技园", "深圳", ""))
        assertNull(client.resolve("", "深圳", "fake-key"))
    }

    @Test
    fun `通勤设置JSON往返`() {
        val json = Json { ignoreUnknownKeys = true }
        val original = CommuteSettings(homeStation = "科技园", homeWalkMeters = 830, manualMinutes = 45)
        val back = json.decodeFromString<CommuteSettings>(
            json.encodeToString<CommuteSettings>(original),
        )
        assertEquals(original, back)
    }
}
