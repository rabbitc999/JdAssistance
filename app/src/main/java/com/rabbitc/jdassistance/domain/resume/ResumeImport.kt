package com.rabbitc.jdassistance.domain.resume

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 结构化简历 JSON 的导入解析（纯函数，JVM 可单测）。 */
object ResumeImport {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 支持两种格式：
     * 1. 纯 `ResumeStructure` JSON（基本信息 + 各分区）；
     * 2. 本地备份 JSON，取其中 `resume.structuredJson`。
     *
     * 解析失败或内容全空返回 null，调用方据此拒绝写盘，避免空导入覆盖已有事实库。
     */
    fun parse(text: String?): ResumeStructure? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            val root = json.parseToJsonElement(text).jsonObject
            val structured = if (root["format"]?.jsonPrimitive?.content == "jdassistance-backup") {
                root["resume"]?.jsonObject?.get("structuredJson")?.jsonPrimitive?.content
                    ?: return@runCatching null
            } else {
                text
            }
            json.decodeFromString<ResumeStructure>(structured).takeIf { it.hasContent() }
        }.getOrNull()
    }

    private fun ResumeStructure.hasContent(): Boolean =
        name.isNotBlank() || intention.isNotBlank() || phone.isNotBlank() ||
            strengths.isNotEmpty() || projects.isNotEmpty() || work.isNotEmpty() ||
            school.isNotEmpty() || customSections.any { it.name.isNotBlank() || it.entries.isNotEmpty() }
}
