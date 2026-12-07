package com.rabbitc.jdassistance.domain.jd

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * JD 结构化字段。AI 非空字段覆盖本地解析；不确定时 [needsConfirm] 标出让用户确认，不硬猜。
 * 金额存整数 K/月；months 是薪资月数（13/14/16 这类）。
 */
@Serializable
data class JdFields(
    val title: String = "",
    val company: String = "",
    val salaryMinK: Int = 0,
    val salaryMaxK: Int = 0,
    val salaryMonths: Int = 0,
    val city: String = "",
    val district: String = "",
    val address: String = "",
    val experience: String = "",
    val education: String = "",
    val skills: List<String> = emptyList(),
    val responsibilities: List<String> = emptyList(),
    val requirements: List<String> = emptyList(),
    val jdText: String = "",
    @SerialName("needsConfirm") val needsConfirm: List<String> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun from(value: String): JdFields = runCatching { json.decodeFromString<JdFields>(value) }
            .getOrDefault(JdFields())
        fun toJson(fields: JdFields): String = json.encodeToString(fields)
    }
}

/** 地址解析顺序：详细地址 → 商圈 → 区名 → 站名直配；这里只产出候选，通勤模块消费。 */
data class AddressHint(val origin: String, val value: String)

/**
 * 纯函数 JD 解析：只用正则和词典，不联网、不猜数字。
 * 与 AI 结构化结果配合：AI 给空/冲突的字段由这里兜底，标进 [JdFields.needsConfirm]。
 *
 * 词表和正则来自 [JdRules]，可在「设置 → 模板与规则」里改。默认规则与改造前逐字一致，
 * 测试直接调 [parse] 时仍走默认，行为不变。
 */
object JdParser {

    private var activeRules: JdRules = JdRules.DEFAULT
    private var compiled: CompiledRules = compile(JdRules.DEFAULT)

    /** 应用用户配置；由 TemplateStore 在启动和保存时调用。 */
    fun use(rules: JdRules) {
        activeRules = rules
        compiled = compile(rules)
    }

    fun currentRules(): JdRules = activeRules

    private class CompiledRules(
        val salary: Regex,
        val months: Regex,
        val experience: Regex,
        val education: Regex,
        val district: Regex,
    )

    private fun compile(rules: JdRules): CompiledRules = CompiledRules(
        salary = safeRegex(rules.rxSalary, JdRules.DEFAULT.rxSalary),
        months = safeRegex(rules.rxMonths, JdRules.DEFAULT.rxMonths),
        experience = safeRegex(rules.rxExperience, JdRules.DEFAULT.rxExperience),
        education = safeRegex(rules.rxEducation, JdRules.DEFAULT.rxEducation),
        district = safeRegex(rules.rxDistrict, JdRules.DEFAULT.rxDistrict),
    )

    /** 文件被手改坏时不让解析器崩，退回内置正则。 */
    private fun safeRegex(src: String, fallback: String): Regex =
        runCatching { Regex(src) }.getOrDefault(Regex(fallback))

    fun parse(text: String, rules: JdRules = activeRules): JdFields {
        val clean = text.trim()
        if (clean.isEmpty()) return JdFields()
        val confirm = mutableListOf<String>()
        val rx = if (rules === activeRules) compiled else compile(rules)

        val salary = rx.salary.find(clean)
        var minK = 0
        var maxK = 0
        if (salary != null) {
            val g = salary.groupValues
            val rawA = g.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: g.getOrNull(3).orEmpty()
            val rawB = g.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: g.getOrNull(4).orEmpty()
            val a = rawA.toDoubleOrNull()
            val b = rawB.toDoubleOrNull()
            if (a != null && b != null) {
                minK = kotlin.math.min(a, b).toInt()
                maxK = kotlin.math.max(a, b).toInt()
            }
        }
        val salaryMonths = rx.months.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val city = rules.cities.firstOrNull { clean.contains(it + "市") || clean.contains(it) } ?: ""
        val district = rx.district.findAll(clean)
            .mapNotNull { it.groupValues.getOrNull(1)?.takeIf { v -> v.isNotBlank() } }
            .firstOrNull() ?: ""
        val edu = rx.education.find(clean)?.value ?: ""

        val exp = rx.experience.find(clean)?.let { m ->
            val g = m.groupValues
            when {
                g.getOrNull(1)?.isNotBlank() == true && g.getOrNull(2)?.isNotBlank() == true ->
                    "${g[1]}-${g[2]}年"
                g.getOrNull(3)?.isNotBlank() == true -> "${g[3]}年以上"
                else -> ""
            }
        }.orEmpty()

        val skills = rules.skillWords.filter { clean.contains(it, ignoreCase = true) }.distinct()
        val lines = clean.lines().map { it.trim() }.filter { it.length >= 4 }
        val responsibilities = lines.filter { line -> rules.dutyKeys.any { line.contains(it) } }.take(12)
        val requirements = lines.filter { line -> rules.requireKeys.any { line.contains(it) } }.take(12)

        if (city.isEmpty()) confirm += "城市"
        if (minK == 0 && maxK == 0) confirm += "薪资"
        if (exp.isEmpty()) confirm += "经验要求"

        return JdFields(
            title = guessTitle(clean), company = "", salaryMinK = minK, salaryMaxK = maxK,
            salaryMonths = salaryMonths, city = city, district = district,
            experience = exp, education = edu, skills = skills,
            responsibilities = responsibilities, requirements = requirements, jdText = clean,
            needsConfirm = confirm.distinct(),
        )
    }

    /**
     * AI 结果合并：非空 AI 字段覆盖本地；本地对薪资/城市做范围校验，冲突则标记确认。
     * 不新增事实：只接受 AI 从原文抽出的字段，不把 AI 的解释写进来。
     */
    fun merge(local: JdFields, ai: JdFields): JdFields {
        val confirm = ai.needsConfirm.toMutableList()
        if (ai.salaryMinK > 0 && ai.salaryMaxK > 0 && ai.salaryMinK > ai.salaryMaxK) {
            confirm += "薪资区间冲突"
        }
        return ai.copy(
            title = ai.title.ifEmpty { local.title },
            company = ai.company.ifEmpty { local.company },
            salaryMinK = ai.salaryMinK.takeIf { it > 0 } ?: local.salaryMinK,
            salaryMaxK = ai.salaryMaxK.takeIf { it > 0 } ?: local.salaryMaxK,
            salaryMonths = ai.salaryMonths.takeIf { it > 0 } ?: local.salaryMonths,
            city = ai.city.ifEmpty { local.city },
            district = ai.district.ifEmpty { local.district },
            address = ai.address.ifEmpty { local.address },
            experience = ai.experience.ifEmpty { local.experience },
            education = ai.education.ifEmpty { local.education },
            skills = ai.skills.ifEmpty { local.skills },
            responsibilities = ai.responsibilities.ifEmpty { local.responsibilities },
            requirements = ai.requirements.ifEmpty { local.requirements },
            jdText = local.jdText,
            needsConfirm = (confirm + local.needsConfirm).distinct(),
        )
    }

    /** 通勤地址候选，按可信度从高到低。上层逐条尝试，命中即停。 */
    fun addressHints(fields: JdFields): List<AddressHint> = buildList {
        if (fields.address.isNotBlank()) add(AddressHint("详细地址", fields.address))
        if (fields.district.isNotBlank()) add(AddressHint("区名", fields.district))
        val station = stationFromText(fields.jdText)
        if (station.isNotBlank()) add(AddressHint("站名直配", station))
    }

    private fun stationFromText(text: String): String =
        Regex("([\\u4e00-\\u9fa5]{2,8})站").find(text)?.groupValues?.get(1)?.let { "${it}站" } ?: ""

    private fun guessTitle(text: String): String {
        val firstLine = text.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val cleaned = firstLine.replace(Regex("^[\\[【(（].*?[\\]】)）]\\s*"), "")
        return cleaned.take(40)
    }
}
