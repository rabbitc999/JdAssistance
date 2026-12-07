package com.rabbitc.jdassistance.jd

import com.rabbitc.jdassistance.ai.prompt.PromptTemplates
import com.rabbitc.jdassistance.ai.prompt.TemplateEngine
import com.rabbitc.jdassistance.domain.jd.JdParser
import com.rabbitc.jdassistance.domain.jd.JdRules
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模板与规则：保住「改了真的生效 / 写坏真的拦下 / 不改时行为不变」三条。
 * 这些测试会动全局配置，tearDown 必须恢复默认，否则会影响 PromptTemplateTest。
 */
class TemplateSettingsTest {

    @After
    fun tearDown() {
        JdParser.use(JdRules.DEFAULT)
        PromptTemplates.applyOverrides(emptyMap())
    }

    @Test
    fun `默认规则解析核心字段与改造前一致`() {
        val f = JdParser.parse("Android 20-30K 深圳 3-5年 本科 Kotlin 负责客户端开发")
        assertEquals(20, f.salaryMinK)
        assertEquals(30, f.salaryMaxK)
        assertEquals("深圳", f.city)
        assertEquals("3-5年", f.experience)
        assertEquals("本科", f.education)
        assertTrue(f.skills.contains("Kotlin"))
        assertTrue(f.responsibilities.any { it.contains("负责") })
    }

    @Test
    fun `用户词表让本地解析多认一个技能与城市`() {
        JdParser.use(
            JdRules.DEFAULT.copy(
                cities = JdRules.DEFAULT.cities + "雄安",
                skillWords = JdRules.DEFAULT.skillWords + "Compose",
            ),
        )
        val f = JdParser.parse("Compose 工程师 25-35K 雄安 3-5年 本科 负责客户端")
        assertTrue("新技能词没生效", f.skills.contains("Compose"))
        assertEquals("新城市没生效", "雄安", f.city)
        assertEquals(25, f.salaryMinK)
    }

    @Test
    fun `坏正则空词表和捕获组不够都会被拦下`() {
        assertNull(JdRules.validate(JdRules.DEFAULT))
        assertTrue(JdRules.validate(JdRules.DEFAULT.copy(cities = emptyList()))!!.contains("城市表"))
        assertTrue(JdRules.validate(JdRules.DEFAULT.copy(rxSalary = "(["))!!.contains("薪资正则"))
        assertTrue(JdRules.validate(JdRules.DEFAULT.copy(rxSalary = "\\d+"))!!.contains("分组"))
    }

    @Test
    fun `规则 JSON 往返保字段且坏文件退默认`() {
        val json = JdRules.toJson(JdRules.DEFAULT.copy(cities = listOf("深圳")))
        val back = JdRules.fromJson(json)
        assertEquals(listOf("深圳"), back.cities)
        assertEquals(JdRules.DEFAULT.rxSalary, back.rxSalary)
        assertEquals(JdRules.DEFAULT, JdRules.fromJson("坏掉的 json"))
    }

    @Test
    fun `模板覆盖优先于打包默认且能撤回`() {
        val name = "system_buddy"
        // include 会展开，默认渲染结果不等于模板原文，所以拿渲染结果做基线
        val original = PromptTemplates.render(name)
        PromptTemplates.applyOverrides(mapOf(name to "用户自定义提示词"))
        assertEquals("用户自定义提示词", PromptTemplates.render(name))
        PromptTemplates.applyOverrides(emptyMap())
        assertEquals(original, PromptTemplates.render(name))
    }

    @Test
    fun `带变量的模板用覆盖版渲染`() {
        PromptTemplates.applyOverrides(mapOf("task_interview_next" to "问：{{ answer }}"))
        assertEquals(
            "问：我做了 A",
            PromptTemplates.render("task_interview_next", mapOf("answer" to "我做了 A")),
        )
    }

    @Test
    fun `模板语法校验抓得住没闭合的控制块`() {
        val engine = TemplateEngine { PromptTemplates.raw(it) }
        assertNull(engine.validate("正常文本 {{ name }}"))
        assertTrue(engine.validate("{% if x %}少了 endif")!!.contains("endif"))
    }
}
