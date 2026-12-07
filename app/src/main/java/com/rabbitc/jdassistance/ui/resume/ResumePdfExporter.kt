package com.rabbitc.jdassistance.ui.resume

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.rabbitc.jdassistance.domain.resume.PdfTemplate
import com.rabbitc.jdassistance.domain.resume.PdfTemplates
import java.io.File

/** A4 离线 PDF：同一文本 + 同一模板必然得到同一排版，不依赖网络或字体下载。 */
object ResumePdfExporter {

    data class Result(val file: File, val pages: Int)

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private val sections = listOf("工作经历", "项目经历", "教育经历", "技能", "自我评价", "证书")

    fun export(
        context: Context,
        text: String,
        template: PdfTemplate = PdfTemplates.all[0],
        outDir: File = File(context.filesDir, "resume"),
    ): Result {
        val doc = PdfDocument()
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var canvas: Canvas = page.canvas
        var y = template.margin
        val margin = template.margin
        val textW = (PAGE_W - margin * 2).toInt()

        val bodyPaint = paint(template.bodySize)
        val titlePaint = paint(template.sectionSize, bold = true)
        val namePaint = paint(template.nameSize, bold = true)
        val itemPaint = paint(template.itemSize, bold = true)
        val dividerPaint = Paint().apply { color = Color.rgb(190, 190, 190); strokeWidth = 0.8f }

        fun layout(content: String, p: TextPaint): StaticLayout =
            StaticLayout.Builder.obtain(content, 0, content.length, p, textW)
                .setAlignment(if (p === namePaint && template.centerName) Layout.Alignment.ALIGN_CENTER
                              else Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, template.lineSpacing)
                .build()

        fun nextPageIfNeeded(height: Float) {
            if (y + height <= PAGE_H - margin) return
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            canvas = page.canvas
            y = margin
        }

        fun draw(content: String, p: TextPaint, gap: Float = 2f) {
            if (content.isBlank()) return
            val sl = layout(content, p)
            nextPageIfNeeded(sl.height.toFloat())
            canvas.save()
            canvas.translate(margin, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + gap
        }

        fun divider() {
            if (!template.divider) return
            canvas.drawLine(margin, y, PAGE_W - margin, y, dividerPaint)
            y += 10f
        }

        // 结构化主稿带 md 标记，这里只做排版转换，不新增任何内容
        text.lines().map { it.trim() }.filter { it.isNotBlank() }.forEach { raw ->
            when {
                raw.startsWith("## ") -> {
                    y += template.sectionGap
                    draw(raw.removePrefix("## ").plain(), titlePaint, 10f)
                    divider()
                }
                raw.startsWith("# ") -> {
                    draw(raw.removePrefix("# ").plain(), namePaint, 8f)
                    if (template.centerName) y += 6f
                }
                raw.startsWith("### ") -> draw(raw.removePrefix("### ").plain(), itemPaint, 4f)
                raw.startsWith("- ") -> draw(template.bullet + raw.removePrefix("- ").plain(), bodyPaint)
                sections.any { raw == it || raw.startsWith(it + "：") } -> {
                    y += template.sectionGap
                    draw(raw, titlePaint, 10f)
                    divider()
                }
                else -> draw(raw.plain(), bodyPaint)
            }
        }
        doc.finishPage(page)
        outDir.mkdirs()
        val file = File(outDir, "resume-${template.id}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return Result(file, pageNo)
    }

    private fun paint(size: Float, bold: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = Color.rgb(34, 34, 34)
            typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }

    /** 去掉行内加粗标记，保留文字本身。 */
    private fun String.plain(): String = replace(Regex("""\*\*(.+?)\*\*"""), "$1")
}
