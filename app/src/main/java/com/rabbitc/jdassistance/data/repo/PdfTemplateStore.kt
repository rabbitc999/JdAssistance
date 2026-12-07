package com.rabbitc.jdassistance.data.repo

import android.content.Context
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import java.io.File

/** 当前 PDF 模板：一个字符串存 filesDir/settings，不进 Room、不需要 migration。 */
object PdfTemplateStore {
    private const val FILE = "settings/pdf_template.json"

    fun current(context: Context): String =
        runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readText(Charsets.UTF_8) }
            .getOrNull()
            ?.trim()
            ?.let { PdfTemplates.normalize(it) }
            ?: PdfTemplates.CLASSIC

    fun save(context: Context, id: String) {
        val normalized = PdfTemplates.normalize(id)
        val file = File(context.filesDir, FILE)
        file.parentFile?.mkdirs()
        file.writeText(normalized, Charsets.UTF_8)
    }
}
