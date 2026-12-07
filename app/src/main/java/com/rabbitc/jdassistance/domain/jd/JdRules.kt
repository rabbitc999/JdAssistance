package com.rabbitc.jdassistance.domain.jd

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * JD 本地解析的可配置规则：把原先写死在 [JdParser] 里的词表和正则搬到这里。
 *
 * 用户改过的版本存 `filesDir/settings/jd_rules.json`，启动时由 TemplateStore 应用到
 * [JdParser.use]。没改过时就是 [DEFAULT]，现有解析行为和单测都不变。
 *
 * 只暴露「词表」和「正则」两类：词表一行一个，正则一条一个。JSON 对普通用户不友好
 * （引号、逗号、转义错一个整份作废），因此设置页用固定表单编辑，这里只负责校验与序列化。
 */
@Serializable
data class JdRules(
    val cities: List<String> = listOf(
        "北京", "上海", "广州", "深圳", "杭州", "南京", "成都", "重庆", "武汉", "西安",
        "苏州", "天津", "长沙", "郑州", "合肥", "青岛", "宁波", "东莞", "佛山", "厦门",
    ),
    val skillWords: List<String> = listOf(
        "Java", "Kotlin", "Python", "Go", "C++", "Android", "iOS", "Flutter", "React", "Vue",
        "TypeScript", "JavaScript", "Spring", "MySQL", "Redis", "Kubernetes", "Docker", "SQL",
        "数据分析", "产品", "运营", "设计", "Figma", "机器学习", "大模型", "LLM", "推荐", "算法",
    ),
    val dutyKeys: List<String> = listOf("负责", "参与", "主导", "承担"),
    val requireKeys: List<String> = listOf("要求", "熟悉", "精通", "优先", "经验", "学历"),
    val rxSalary: String =
        "(?:月薪|薪资|薪酬|工资)?\\s*(\\d{1,3}(?:\\.\\d+)?)\\s*[kK千]\\s*[-~—至到]\\s*(\\d{1,3}(?:\\.\\d+)?)\\s*[kK千]" +
            "|(?:月薪|薪资|薪酬|工资)?\\s*(\\d{2,3}(?:\\.\\d+)?)\\s*[-~—至到]\\s*(\\d{2,3}(?:\\.\\d+)?)\\s*[kK千]",
    val rxMonths: String = "(\\d{1,2})\\s*薪",
    val rxExperience: String = "(\\d{1,2})\\s*[-~—到]\\s*(\\d{1,2})\\s*年|(\\d{1,2})\\s*年以上",
    val rxEducation: String = "博士|硕士|研究生|本科|大专|高中|学历不限",
    val rxDistrict: String = "([\\u4e00-\\u9fa5]{2,6}(?:区|县))",
) {
    companion object {
        val DEFAULT: JdRules = JdRules()

        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun fromJson(text: String?): JdRules =
            if (text.isNullOrBlank()) DEFAULT
            else runCatching { json.decodeFromString<JdRules>(text) }.getOrDefault(DEFAULT)

        fun toJson(rules: JdRules): String = json.encodeToString(rules)

        /**
         * 保存前校验。返回可读错误，null 表示可用。
         *
         * 正则必须当场编译：写坏后静默退回默认值的话，用户会以为自己改成功了。
         * 词表为空不让过——空表会让对应字段永远解析不出来。
         */
        fun validate(rules: JdRules): String? {
            val empty = buildList {
                if (rules.cities.isEmpty()) add("城市表")
                if (rules.skillWords.isEmpty()) add("技能词表")
                if (rules.dutyKeys.isEmpty()) add("职责关键词")
                if (rules.requireKeys.isEmpty()) add("要求关键词")
            }
            if (empty.isNotEmpty()) return "${empty.joinToString("、")}不能为空"

            val regexes = listOf(
                "薪资正则" to rules.rxSalary,
                "薪数正则" to rules.rxMonths,
                "经验正则" to rules.rxExperience,
                "学历正则" to rules.rxEducation,
                "区县正则" to rules.rxDistrict,
            )
            for ((label, src) in regexes) {
                if (src.isBlank()) return "$label 不能为空"
                val error = runCatching { Regex(src) }.exceptionOrNull()
                if (error != null) return "$label 写坏了：${error.message}"
            }
            // 薪资解析要读第 1~4 个捕获组；组数不够不会崩，但会静默解析不出薪资，提前拦下
            if (Regex(rules.rxSalary).find("20-30K")?.groupValues?.size?.let { it < 5 } == true) {
                return "薪资正则至少要留 4 个括号分组，否则解析不出数字"
            }
            return null
        }
    }
}
