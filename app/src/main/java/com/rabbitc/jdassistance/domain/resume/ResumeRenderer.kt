package com.rabbitc.jdassistance.domain.resume

/**
 * 结构化事实库 → md 主稿底稿（纯函数，JVM 可单测）。
 *
 * 格式约定与 MetroAndroid 的 md2resume 一致：头部一行 2~3 个字段省版面；
 * `##` 分区、`### 名称 | 起 | 止` 条目、`- **小标题** 正文` 要点。
 * 渲染只做重排和措辞中性的连接，不新增任何事实、数字或证书。
 */
object ResumeRenderer {

    fun render(s: ResumeStructure): String = buildString {
        append("# ").append(s.name.ifBlank { "姓名" }).append('\n')

        val head = mutableListOf<Pair<String, String>>()
        s.intention.takeIf { it.isNotBlank() }?.let { head += "intention" to it }
        s.city.takeIf { it.isNotBlank() }?.let { head += "city" to it }
        s.phone.takeIf { it.isNotBlank() }?.let { head += "phone" to it }
        s.email.takeIf { it.isNotBlank() }?.let { head += "email" to it }
        s.major.takeIf { it.isNotBlank() }?.let { head += "major" to it }
        s.education.takeIf { it.isNotBlank() }?.let { head += "education" to it }
        s.workYears.takeIf { it.isNotBlank() }?.let { head += "workyears" to it }
        if (head.isEmpty()) head += "intention" to "目标岗位待补充"
        head.chunked(3).forEach { row ->
            append(row.joinToString(" | ") { (k, v) -> "$k: $v" }).append('\n')
        }

        if (s.strengths.isNotEmpty()) {
            append('\n').append("## 个人优势").append('\n')
            s.strengths.filter { it.isNotBlank() }.forEach { append("- ").append(it).append('\n') }
        }
        appendEntries("项目经历", s.projects) { entry ->
            append("- **项目内容** ").append(entry.role).append('\n')
            bullets(entry.detail)
            entry.tags.takeIf { it.isNotBlank() }?.let { append("- **技术栈** ").append(it).append('\n') }
        }
        appendEntries("工作经历", s.work) { entry ->
            if (entry.role.isNotBlank()) append("- **岗位职责** ").append(entry.role).append('\n')
            bullets(entry.detail)
            entry.tags.takeIf { it.isNotBlank() }?.let { append("- **技能标签** ").append(it).append('\n') }
        }
        appendEntries("教育经历", s.school) { entry ->
            entry.role.takeIf { it.isNotBlank() }?.let { append("- **专业** ").append(it).append('\n') }
            bullets(entry.detail)
        }
        normalizeCustomSections(s.customSections).forEach { section ->
            appendCustomEntries(section.name, section.entries)
        }
    }.trimEnd() + "\n"

    /**
     * 分区名清洗与同名合并：空名不渲染；换行会破坏 md 分区，统一压成空格；
     * 同名分区合并条目，避免误操作产生重复的 `##` 标题。顺序保留首次出现位置。
     */
    fun normalizeCustomSections(sections: List<ResumeCustomSection>): List<ResumeCustomSection> {
        val merged = LinkedHashMap<String, MutableList<ResumeEntry>>()
        sections.forEach { section ->
            val name = section.name.trim().replace('\r', ' ').replace('\n', ' ').trim()
            if (name.isBlank()) return@forEach
            merged.getOrPut(name) { mutableListOf() }.addAll(section.entries)
        }
        return merged.map { (name, entries) -> ResumeCustomSection(name, entries) }
    }

    /** 自定义经历只用中性小标题，不替用户判断这是社团还是志愿。 */
    private fun StringBuilder.appendCustomEntries(title: String, entries: List<ResumeEntry>) {
        val valid = entries.filter { it.title.isNotBlank() }
        if (valid.isEmpty()) return
        append('\n').append("## ").append(title).append('\n')
        valid.forEach { entry ->
            val (start, end) = splitPeriod(entry.period)
            append("### ").append(entry.title).append(" | ").append(start).append(" | ").append(end).append('\n')
            entry.role.takeIf { it.isNotBlank() }?.let { append("- **角色 / 职责** ").append(it).append('\n') }
            bullets(entry.detail)
            entry.tags.takeIf { it.isNotBlank() }?.let { append("- **标签** ").append(it).append('\n') }
        }
    }

    private fun StringBuilder.bullets(detail: String) {
        detail.lines().map { it.trim().removePrefix("- ").trim() }
            .filter { it.isNotBlank() }
            .forEach { append("- ").append(it).append('\n') }
    }

    private fun StringBuilder.appendEntries(
        title: String,
        entries: List<ResumeEntry>,
        body: StringBuilder.(ResumeEntry) -> Unit,
    ) {
        val valid = entries.filter { it.title.isNotBlank() }
        if (valid.isEmpty()) return
        append('\n').append("## ").append(title).append('\n')
        valid.forEach { entry ->
            val (start, end) = splitPeriod(entry.period)
            append("### ").append(entry.title).append(" | ").append(start).append(" | ").append(end).append('\n')
            body(entry)
        }
    }

    /**
     * `2022-01 - 2024-06` / `2022年09月-至今` → 起止两段。
     *
     * 不能无脑按 `-` split：`2023-01` 这种日期内部的连字符会被切开。
     * 优先找带空格的分隔符，其次只在中文字段写法里用单个连字符。
     */
    fun splitPeriod(period: String): Pair<String, String> {
        val text = period.trim()
        if (text.isBlank()) return "" to ""
        val spaced = text.split(Regex("""\s+[-–~—]\s+|[~～—]"""))
            .map { it.trim() }.filter { it.isNotBlank() }
        if (spaced.size >= 2) return spaced[0] to spaced[1]
        val simple = text.split('-', '–').map { it.trim() }.filter { it.isNotBlank() }
        if (simple.size >= 2 && simple[0].contains('年')) return simple[0] to simple[1]
        return text to ""
    }

    fun periodOf(start: String, end: String): String = when {
        start.isBlank() && end.isBlank() -> ""
        end.isBlank() -> start
        start.isBlank() -> end
        else -> "$start - $end"
    }
}
