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
import java.io.File

/** A4 离线 PDF：同一版本 + 同一文本必然得到同一排版，不依赖网络或字体下载。 */
object ResumePdfExporter {

    data class Result(val file: File, val pages: Int)

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 42f
    private const val TEXT_W = PAGE_W - MARGIN * 2

    private val sections = listOf("工作经历", "项目经历", "教育经历", "技能", "自我评价", "证书")

    fun export(context: Context, text: String, version: Int, outDir: File = File(context.filesDir, "resume")): Result {
        val doc = PdfDocument()
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var canvas: Canvas = page.canvas
        var y = MARGIN

        val bodyPaint = paint(9.5f)
        val titlePaint = paint(13f, bold = true)
        val namePaint = paint(19f, bold = true)
        val metaPaint = paint(9f, color = Color.rgb(90, 90, 90))

        fun nextPageIfNeeded(height: Float) {
            if (y + height <= PAGE_H - MARGIN) return
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            canvas = page.canvas
            y = MARGIN
        }

        fun layout(content: String, p: TextPaint, width: Int = TEXT_W.toInt()): StaticLayout =
            StaticLayout.Builder.obtain(content, 0, content.length, p, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.35f)
                .build()

        fun draw(content: String, p: TextPaint, gap: Float = 2f) {
            val sl = layout(content, p)
            nextPageIfNeeded(sl.height.toFloat())
            canvas.save()
            canvas.translate(MARGIN, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + gap
        }

        draw("简历 v$version", metaPaint, 6f)
        val itemPaint = paint(10f, bold = true)
        fun divider() {
            val p = Paint().apply { color = Color.rgb(190, 190, 190); strokeWidth = 0.8f }
            canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, p)
            y += 10f
        }
        // 结构化主稿带 md 标记，这里只做排版转换，不新增任何内容
        text.lines().map { it.trim() }.filter { it.isNotBlank() }.forEach { raw ->
            when {
                raw.startsWith("## ") -> {
                    y += 8f
                    draw(raw.removePrefix("## ").plain(), titlePaint, 10f)
                    divider()
                }
                raw.startsWith("# ") -> draw(raw.removePrefix("# ").plain(), namePaint, 8f)
                raw.startsWith("### ") -> draw(raw.removePrefix("### ").plain(), itemPaint, 4f)
                raw.startsWith("- ") -> draw("· " + raw.removePrefix("- ").plain(), bodyPaint)
                sections.any { raw == it || raw.startsWith(it + "：") } -> {
                    y += 8f
                    draw(raw, titlePaint, 10f)
                    divider()
                }
                else -> draw(raw.plain(), metaPaint)
            }
        }
        doc.finishPage(page)
        outDir.mkdirs()
        val file = File(outDir, "resume-v$version.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return Result(file, pageNo)
    }

    private fun paint(size: Float, bold: Boolean = false, color: Int = Color.rgb(34, 34, 34)) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }

    /** 去掉行内加粗标记，保留文字本身。 */
    private fun String.plain(): String = replace(Regex("""\*\*(.+?)\*\*"""), "$1")
}
