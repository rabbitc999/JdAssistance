package com.rabbitc.jdassistance.domain.resume

import kotlinx.serialization.Serializable

/** 主简历的事实单元：公司、项目、职责、数字、证书。AI 只能重组这些，不能新增。 */
@Serializable
data class ResumeFact(
    val id: String,
    val section: String,
    val text: String,
    val kind: Kind,
) {
    enum class Kind { COMPANY, PROJECT, DUTY, METRIC, CERT, OTHER }
}

/** 改写 diff：用户确认后才会写入新版本。 */
@Serializable
data class ResumePatch(
    val section: String,
    val before: String,
    val after: String,
    val reason: String,
    /** 改后引用到的事实 id；必须全部来自主简历。 */
    val factIds: List<String> = emptyList(),
)

/**
 * 事实锁：校验 diff 没有新增公司/数字/证书。
 * 不靠模型自觉，用代码把「新增数字」「新公司名」「新证书词」挡住。
 */
object ResumeFactLock {

    private val number = Regex("\\d+(?:\\.\\d+)?\\s*(?:%|万|亿|人|天|小时|年|个月|倍|k|K)?")
    private val certWords = listOf("CPA", "PMP", "CET", "软考", "证书", "认证", "执业资格")
    private val companySuffix = listOf("有限公司", "科技", "集团", "银行", "研究院", "中心")

    fun facts(rawText: String, structuredJson: String = "{}"): List<ResumeFact> {
        val out = mutableListOf<ResumeFact>()
        var section = "其他"
        var index = 0
        rawText.lines().map { it.trim() }.filter { it.isNotBlank() }.forEach { line ->
            if (line.length <= 12 && !line.contains("：") && !line.contains(":")) {
                val known = listOf("工作经历", "项目经历", "教育经历", "技能", "自我评价", "证书")
                if (known.any { line.contains(it) }) {
                    section = line
                    return@forEach
                }
            }
            val kind = when {
                companySuffix.any { line.contains(it) } -> ResumeFact.Kind.COMPANY
                number.containsMatchIn(line) -> ResumeFact.Kind.METRIC
                certWords.any { line.contains(it, ignoreCase = true) } -> ResumeFact.Kind.CERT
                line.contains("负责") || line.contains("主导") || line.contains("参与") -> ResumeFact.Kind.DUTY
                else -> ResumeFact.Kind.OTHER
            }
            out += ResumeFact("f${index++}", section, line, kind)
        }
        // 结构化 JSON 里的项目由调用方解析后合并；这里只保证原始文本事实齐全。
        return out
    }

    /**
     * 返回违规原因列表；空列表表示通过。
     * 规则：after 中的数字、公司后缀、证书词都必须在 before 或事实库中出现过。
     */
    fun validate(patches: List<ResumePatch>, rawText: String): List<String> {
        val facts = facts(rawText)
        val allowedFactIds = facts.map { it.id }.toSet()
        val violations = mutableListOf<String>()
        patches.forEachIndexed { idx, patch ->
            patch.factIds.firstOrNull { it !in allowedFactIds }?.let {
                violations += "第 ${idx + 1} 条引用了不存在的事实 $it"
            }
            val baseline = patch.before + " " + facts.joinToString(" ") { it.text }
            val newNumbers = number.findAll(patch.after).map { it.value.trim() }
                .filterNot { baseline.contains(it) }.toList()
            if (newNumbers.isNotEmpty()) {
                violations += "第 ${idx + 1} 条新增了数字：${newNumbers.joinToString("、")}"
            }
            val newCompanies = companySuffix.filter {
                patch.after.contains(it) && !baseline.contains(it)
            }
            if (newCompanies.isNotEmpty()) {
                violations += "第 ${idx + 1} 条新增了公司/机构描述：${newCompanies.joinToString("、")}"
            }
            val newCerts = certWords.filter {
                patch.after.contains(it, ignoreCase = true) && !baseline.contains(it, ignoreCase = true)
            }
            if (newCerts.isNotEmpty()) {
                violations += "第 ${idx + 1} 条新增了证书/认证：${newCerts.joinToString("、")}"
            }
        }
        return violations
    }
}
