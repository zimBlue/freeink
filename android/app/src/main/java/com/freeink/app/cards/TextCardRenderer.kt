package com.freeink.app.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

enum class TextCardTemplate(val label: String) {
    RED_HEADER("红顶"),
    STATUS("红框"),
    SIMPLE("极简"),
    SOLID("纯色"),
    PHOTO("相册"),
}

object TextCardRenderer {
    fun render(
        width: Int,
        height: Int,
        title: String,
        body: String,
        template: TextCardTemplate,
        centered: Boolean = false,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val margin = maxOf(12, width / 20)
        val red = Color.rgb(200, 0, 0)
        val paint = Paint()
        val w = width.toFloat()
        val h = height.toFloat()

        fun text(
            content: String,
            top: Int,
            bottom: Int,
            size: Int,
            color: Int = Color.BLACK,
            bold: Boolean = false,
            middle: Boolean = false,
            inset: Int = margin,
        ) {
            if (content.isBlank() || top >= bottom) return
            val pen = TextPaint().apply {
                this.color = color
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val align = if (centered || template == TextCardTemplate.STATUS) {
                Layout.Alignment.ALIGN_CENTER
            } else {
                Layout.Alignment.ALIGN_NORMAL
            }
            // Fit the same note on either panel, including explicit line breaks and CJK text.
            var fontSize = size
            var layout: StaticLayout
            do {
                pen.textSize = fontSize.toFloat()
                fontSize--
                layout = StaticLayout.Builder.obtain(content, 0, content.length, pen, width - inset * 2)
                    .setAlignment(align)
                    .setIncludePad(false)
                    .build()
            } while (layout.height > bottom - top && fontSize >= 9)
            canvas.save()
            canvas.clipRect(inset, top, width - inset, bottom)
            val offset = if (middle) maxOf(0, (bottom - top - layout.height) / 2) else 0
            canvas.translate(inset.toFloat(), (top + offset).toFloat())
            layout.draw(canvas)
            canvas.restore()
        }

        when (template) {
            TextCardTemplate.RED_HEADER -> {
                val header = minOf(64, height / 4)
                paint.color = red
                canvas.drawRect(0f, 0f, w, header.toFloat(), paint)
                text(title, 0, header, header / 2, Color.WHITE, bold = true, middle = true)
                text(body, header + margin, height - margin, minOf(26, width / 14))
            }
            TextCardTemplate.STATUS -> {
                paint.color = red
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = maxOf(4f, w / 80f)
                val m = margin / 2f
                canvas.drawRect(m, m, w - m, h - m, paint)
                val status = listOf(title, body).filter(String::isNotBlank).joinToString("\n")
                text(status, margin, height - margin, minOf(48, width / 8), bold = true, middle = true, inset = margin + 4)
            }
            TextCardTemplate.SIMPLE -> {
                paint.color = Color.BLACK
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                canvas.drawRect(2f, 2f, w - 2f, h - 2f, paint)
                val split = if (title.isBlank()) margin else margin + minOf(50, height / 4)
                text(title, margin, split, minOf(28, width / 14), bold = true)
                text(body, split, height - margin, minOf(24, width / 15))
            }
            TextCardTemplate.SOLID, TextCardTemplate.PHOTO -> Unit
        }
        return bitmap
    }
}
