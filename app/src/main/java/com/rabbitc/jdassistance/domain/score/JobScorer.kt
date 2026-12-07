package com.rabbitc.jdassistance.domain.score

import com.rabbitc.jdassistance.domain.jd.JdFields
import kotlinx.serialization.Serializable

/** 评分口径版本：改权重必须升版本，旧分数保留原版本可追溯。 */
@Serializable
data class ScoreWeights(
    val version: String = "v1",
    val commute: Int = 20,
    val salary: Int = 25,
    val match: Int = 30,
    val growth: Int = 15,
    val risk: Int = 10,
) {
    init {
        require(listOf(commute, salary, match, growth, risk).sum() == 100) { "权重之和必须为 100" }
    }
}

@Serializable
data class ScoreItem(
    val name: String,
    val weight: Int,
    val raw: String,
    val score: Int,
    val reason: String,
)

@Serializable
data class ScoreResult(
    val total: Int,
    val weightsVersion: String,
    val items: List<ScoreItem>,
    val risks: List<String>,
    val explanation: String,
)

data class ScoreInput(
    val fields: JdFields,
    val commuteMinutes: Int?,
    val commuteMaxMinutes: Int,
    val expectedMinK: Int,
    val expectedMaxK: Int,
    val yearsExperience: Int,
    val skills: List<String> = emptyList(),
    val flags: Set<String> = emptySet(),
)

/**
 * 确定性 100 分制评分。模型不得算分：这里给分项、原始值、理由和风险。
 * 分数是辅助决策，不是录取概率；文案避免「一定能进」。
 */
object JobScorer {

    fun score(input: ScoreInput, weights: ScoreWeights = ScoreWeights()): ScoreResult {
        val commute = commuteScore(input, weights.commute)
        val salary = salaryScore(input, weights.salary)
        val match = matchScore(input, weights.match)
        val growth = growthScore(input, weights.growth)
        val risk = riskScore(input, weights.risk)
        val items = listOf(commute, salary, match, growth, risk)

        val risks = mutableListOf<String>()
        if (input.commuteMinutes != null && input.commuteMinutes > input.commuteMaxMinutes) {
            risks += "单程通勤 ${input.commuteMinutes} 分钟，超过你设定的 ${input.commuteMaxMinutes} 分钟上限"
        }
        if (input.fields.salaryMinK > 0 && input.fields.salaryMinK < input.expectedMinK / 2) {
            risks += "薪资下限明显低于你的期望区间，需确认是否写的是税前/含绩效"
        }
        if ("outsourcing" in input.flags) risks += "疑似外包 / 派遣用工"
        if ("frequent_travel" in input.flags) risks += "职责描述含频繁出差"
        if ("wide_scope" in input.flags) risks += "职责范围过宽，可能与招聘口径不一致"
        if (input.fields.salaryMinK > 0 && input.fields.salaryMaxK > input.fields.salaryMinK * 3) {
            risks += "薪资区间跨度过大，需与 HR 核实"
        }

        val total = items.sumOf { it.score }
        return ScoreResult(
            total = total.coerceIn(0, 100),
            weightsVersion = weights.version,
            items = items,
            risks = risks,
            explanation = buildString {
                append("总分 $total（100 分制，口径 ${weights.version}）。")
                items.filter { it.score < it.weight * 0.6 }.forEach {
                    append("${it.name}偏弱：${it.reason}。")
                }
                if (risks.isNotEmpty()) append("有 ${risks.size} 项风险需核实。")
            },
        )
    }

    private fun commuteScore(i: ScoreInput, weight: Int): ScoreItem {
        if (i.commuteMinutes == null) {
            return ScoreItem("通勤", weight, "未提供", weight / 2, "手填通勤分钟或补住处/公司地址后再算")
        }
        val ratio = i.commuteMinutes.toDouble() / i.commuteMaxMinutes.coerceAtLeast(1)
        val raw = when {
            i.commuteMinutes <= 30 -> "优秀"
            i.commuteMinutes <= i.commuteMaxMinutes -> "可接受"
            else -> "超时"
        }
        val score = (weight * when {
            ratio <= 0.5 -> 1.0
            ratio <= 1.0 -> 1.0 - (ratio - 0.5) * 0.8
            ratio <= 1.5 -> 0.6 - (ratio - 1.0) * 0.8
            else -> 0.2
        }).toInt().coerceIn(0, weight)
        return ScoreItem("通勤", weight, "${i.commuteMinutes} 分钟（$raw）", score,
            "单程耗时相对上限 ${i.commuteMaxMinutes} 分钟")
    }

    private fun salaryScore(i: ScoreInput, weight: Int): ScoreItem {
        if (i.fields.salaryMinK <= 0) {
            return ScoreItem("待遇", weight, "未提供", weight / 2, "JD 未写薪资，需向 HR 确认")
        }
        val monthsBonus = if (i.fields.salaryMonths > 12) "，${i.fields.salaryMonths} 薪" else ""
        val raw = "${i.fields.salaryMinK}-${i.fields.salaryMaxK}K$monthsBonus"
        val upper = i.fields.salaryMaxK.coerceAtLeast(i.fields.salaryMinK)
        val target = i.expectedMaxK.coerceAtLeast(i.expectedMinK).coerceAtLeast(1)
        val ratio = upper.toDouble() / target
        val score = (weight * when {
            ratio >= 1.2 -> 1.0
            ratio >= 1.0 -> 0.9
            ratio >= 0.8 -> 0.7
            ratio >= 0.6 -> 0.5
            else -> 0.3
        }).toInt()
        return ScoreItem("待遇", weight, raw, score, "与期望上限 ${i.expectedMaxK}K 对比")
    }

    private fun matchScore(i: ScoreInput, weight: Int): ScoreItem {
        val required = i.fields.skills.ifEmpty { i.fields.requirements }
        if (required.isEmpty()) {
            return ScoreItem("匹配度", weight, "字段不足", weight / 2, "JD 未明确技能要求，无法计算匹配度")
        }
        val mine = i.skills.map { it.lowercase() }.toSet()
        val hit = required.count { skill -> mine.any { it.contains(skill.lowercase()) } }
        val ratio = hit.toDouble() / required.size
        val score = (weight * ratio * 0.8 + weight * 0.2).toInt().coerceIn(0, weight)
        return ScoreItem(
            "匹配度", weight, "$hit/${required.size} 项技能命中", score,
            "按 JD 明确的技能项逐条比对，不推测未写的要求",
        )
    }

    private fun growthScore(i: ScoreInput, weight: Int): ScoreItem {
        val text = i.fields.jdText
        val hasMentor = listOf("导师", "带教", "培训", "成长").any { text.contains(it) }
        val hasScope = listOf("架构", "负责人", "owner", "主导").any { text.contains(it, ignoreCase = true) }
        val score = (weight * when {
            hasMentor && hasScope -> 1.0
            hasMentor || hasScope -> 0.75
            else -> 0.55
        }).toInt()
        return ScoreItem("成长 / 稳定性", weight,
            if (hasScope) "有主导职责" else if (hasMentor) "有带教机制" else "信息有限",
            score, "只根据 JD 明示信息判断，不推断团队氛围")
    }

    private fun riskScore(i: ScoreInput, weight: Int): ScoreItem {
        val found = buildList {
            if ("outsourcing" in i.flags) add("外包")
            if ("frequent_travel" in i.flags) add("频繁出差")
            if ("wide_scope" in i.flags) add("职责过宽")
        }
        val score = (weight - found.size * (weight / 4)).coerceIn(0, weight)
        return ScoreItem("风险", weight, found.joinToString().ifEmpty { "无明显风险标记" }, score,
            "风险来自可核对的标记，模型不得自行增减")
    }
}
