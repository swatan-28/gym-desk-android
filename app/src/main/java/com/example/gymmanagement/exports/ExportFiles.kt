package com.example.gymmanagement.exports

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

object ExportFiles {
    fun csv(out: OutputStream, rows: List<List<String>>) {
        val writer = out.bufferedWriter(Charsets.UTF_8)
        writer.write("\uFEFF")
        rows.forEach { row ->
            writer.write(row.joinToString(",") { raw ->
                val trimmed = raw.trimStart()
                val formula = trimmed.firstOrNull() in listOf('=', '+', '-', '@') && !trimmed.matches(Regex("-?[0-9]+(\\.[0-9]+)?"))
                val safe = if (formula || raw.firstOrNull() in listOf('\t', '\r', '\n')) "'$raw" else raw
                "\"${safe.replace("\"", "\"\"")}\""
            }); writer.write("\r\n")
        }
        writer.flush()
    }
    fun pdf(out: OutputStream, lines: List<String>) {
        val document = PdfDocument()
        try {
            var index = 1
            fun page(n: Int) = document.startPage(PdfDocument.PageInfo.Builder(595, 842, n).create())
            var page = page(index)
            var y = 48f
            val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            lines.forEachIndexed { i, line ->
                paint.color = if (i == 0) Color.rgb(162, 35, 52) else Color.rgb(35, 31, 32)
                paint.textSize = if (i == 0) 24f else 13f
                paint.typeface = if (i == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val layout = StaticLayout.Builder.obtain(line, 0, line.length, paint, 497).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                if (y + layout.height > 792f) { document.finishPage(page); page = page(++index); y = 48f }
                page.canvas.save(); page.canvas.translate(49f, y); layout.draw(page.canvas); page.canvas.restore()
                y += layout.height + if (i == 0) 14 else 8
            }
            document.finishPage(page); document.writeTo(out)
        } finally { document.close() }
    }
}
