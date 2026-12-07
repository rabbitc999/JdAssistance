package com.rabbitc.jdassistance.domain.resume

import kotlinx.serialization.Serializable

/** PDF 版式：三款内置模板，字段只描述排版，不包含用户内容。 */
@Serializable
data class PdfTemplate(
    val id: String,
    val label: String,
    val description: String,
    val margin: Float,
    val nameSize: Float,
    val sectionSize: Float,
    val itemSize: Float,
    val bodySize: Float,
    val lineSpacing: Float,
    val sectionGap: Float,
    val divider: Boolean,
    val centerName: Boolean,
    val bullet: String,
)

object PdfTemplates {
    const val CLASSIC = "classic"
    const val MODERN = "modern"
    const val COMPACT = "compact"

    val all = listOf(
        PdfTemplate(
            id = CLASSIC, label = "经典单栏",
            description = "居中姓名、章节分隔线，适合传统投递与打印。",
            margin = 42f, nameSize = 20f, sectionSize = 13f, itemSize = 10.5f, bodySize = 10f,
            lineSpacing = 1.35f, sectionGap = 10f, divider = true, centerName = true, bullet = "· ",
        ),
        PdfTemplate(
            id = MODERN, label = "现代简约",
            description = "左对齐大标题、无分隔线，留白更多，适合互联网岗位。",
            margin = 50f, nameSize = 24f, sectionSize = 12f, itemSize = 10f, bodySize = 9.5f,
            lineSpacing = 1.5f, sectionGap = 16f, divider = false, centerName = false, bullet = "— ",
        ),
        PdfTemplate(
            id = COMPACT, label = "紧凑一页",
            description = "小字号窄边距，尽量压到一页，适合内容较多的简历。",
            margin = 30f, nameSize = 16f, sectionSize = 11f, itemSize = 9f, bodySize = 8.5f,
            lineSpacing = 1.15f, sectionGap = 5f, divider = false, centerName = false, bullet = "· ",
        ),
    )

    fun find(id: String?): PdfTemplate = all.firstOrNull { it.id == id } ?: all[0]

    /** 仅用于 UI 摘要与测试；不合法的值静默回退到经典单栏。 */
    fun normalize(id: String?): String = find(id).id
}
