package com.rabbitc.jdassistance.domain.resume

/**
 * 改写应用器：只做「原文 → 改后」的逐条替换，任何一条未通过事实锁都不落稿。
 * 版本写入由 Repository 负责，这里保持纯函数，方便单测。
 */
object ResumeTailor {

    data class Result(
        val text: String,
        val applied: Int,
        val skipped: List<String>,
        val violations: List<String>,
    )

    fun apply(raw: String, patches: List<ResumePatch>): Result {
        val violations = ResumeFactLock.validate(patches, raw)
        if (violations.isNotEmpty()) return Result(raw, 0, emptyList(), violations)

        var text = raw
        val skipped = mutableListOf<String>()
        var applied = 0
        // 从后往前替换，避免 before 文本重叠时位置漂移。
        patches.sortedByDescending { it.before.length }.forEach { patch ->
            val index = text.indexOf(patch.before)
            if (index < 0 || patch.before.isBlank() || patch.after.isBlank()) {
                skipped += patch.before.ifBlank { "（空原文）" }
                return@forEach
            }
            text = text.substring(0, index) + patch.after + text.substring(index + patch.before.length)
            applied++
        }
        return Result(text, applied, skipped, emptyList())
    }
}
