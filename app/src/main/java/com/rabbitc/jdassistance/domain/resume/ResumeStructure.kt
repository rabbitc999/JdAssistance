package com.rabbitc.jdassistance.domain.resume

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 结构化简历事实库：存 `master_resume.structuredJson`，和 rawText 一起构成唯一事实源。
 *
 * 这里只放用户确认过的真实经历。AI 改写读它、不能往里新增；从它渲染出的 md 只是底稿，
 * 用户仍可在主稿页继续改。不新增 Room 表，不改 schema。
 */
@Serializable
data class ResumeStructure(
    val name: String = "",
    val intention: String = "",
    val city: String = "",
    val phone: String = "",
    val email: String = "",
    val major: String = "",
    val education: String = "",
    val workYears: String = "",
    val strengths: List<String> = emptyList(),
    val projects: List<ResumeEntry> = emptyList(),
    val work: List<ResumeEntry> = emptyList(),
    val school: List<ResumeEntry> = emptyList(),
    /** 社团 / 志愿 / 竞赛 / 证书等由用户命名的经历分区，顺序即渲染顺序。 */
    val customSections: List<ResumeCustomSection> = emptyList(),
) {
    companion object {
        val EMPTY = ResumeStructure()

        private val json = Json { ignoreUnknownKeys = true }

        fun from(value: String?): ResumeStructure =
            if (value.isNullOrBlank() || value == "{}") EMPTY
            else runCatching { json.decodeFromString<ResumeStructure>(value) }.getOrDefault(EMPTY)

        fun toJson(value: ResumeStructure): String = json.encodeToString(value)
    }
}

/** 一条工作 / 项目 / 教育 / 自定义经历。detail 一行一个要点，渲染时逐条变成 bullet。 */
@Serializable
data class ResumeEntry(
    val id: String = "",
    val title: String = "",
    val role: String = "",
    val period: String = "",
    val detail: String = "",
    val tags: String = "",
)

/** 用户自定义经历分区，比如「社团经历」「志愿者经历」。 */
@Serializable
data class ResumeCustomSection(
    val name: String = "",
    val entries: List<ResumeEntry> = emptyList(),
)

/**
 * 删除一条经历：按「分区 + 索引」定位，越界时原样返回，避免误删相邻条目。
 * 返回新结构，由调用方落库（saveResumeStructure 会升版本）。
 */
fun ResumeStructure.withoutEntry(
    section: ResumeSection,
    index: Int,
    sectionIndex: Int = -1,
): ResumeStructure {
    fun drop(list: List<ResumeEntry>): List<ResumeEntry> =
        if (index in list.indices) list.filterIndexed { i, _ -> i != index } else list

    return when (section) {
        ResumeSection.PROJECT -> copy(projects = drop(projects))
        ResumeSection.WORK -> copy(work = drop(work))
        ResumeSection.SCHOOL -> copy(school = drop(school))
        ResumeSection.CUSTOM -> {
            if (sectionIndex !in customSections.indices) return this
            copy(customSections = customSections.mapIndexed { i, custom ->
                if (i == sectionIndex) custom.copy(entries = drop(custom.entries)) else custom
            })
        }
    }
}

/** 删除整个自定义分区；索引越界时原样返回。 */
fun ResumeStructure.withoutCustomSection(index: Int): ResumeStructure =
    if (index !in customSections.indices) this
    else copy(customSections = customSections.filterIndexed { i, _ -> i != index })

/** 条目的归属分类，供编辑页复用。CUSTOM 时用 sectionIndex 定位具体分区。 */
enum class ResumeSection(val label: String) {
    PROJECT("项目经历"), WORK("工作经历"), SCHOOL("教育经历"), CUSTOM("其他经历");

    companion object {
        fun from(name: String): ResumeSection = entries.firstOrNull { it.name == name } ?: WORK

        /** 常见分区名的快捷入口，用户仍可自己输入任意名称。 */
        val presetNames = listOf("社团经历", "志愿者经历", "竞赛获奖", "资格证书", "实习经历")
    }
}
