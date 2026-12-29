package com.freeink.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.freeink.app.BoardType
import com.freeink.app.cards.TextBoxPlacement
import com.freeink.app.cards.TextCardRenderer
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.placement
import kotlin.math.ceil
import kotlin.math.roundToInt

internal enum class Ink(val label: String, val argb: Int) {
    BLACK("黑", Color.BLACK), WHITE("白", Color.WHITE), RED("红", 0xffc80000.toInt()),
}

internal enum class Tool(val label: String) {
    MOVE("移动"), PEN("画笔"), FILL("油漆"), TEXT("文字"), RECT("矩形"), CIRCLE("圆形"),
}

internal data class Paper(
    val template: TextCardTemplate = TextCardTemplate.SOLID,
    val title: AnnotatedString = AnnotatedString(""),
    val body: AnnotatedString = AnnotatedString(""),
    val titlePlacement: TextBoxPlacement = template.placement(true),
    val bodyPlacement: TextBoxPlacement = template.placement(false),
    val background: Ink = Ink.WHITE,
) {
    fun withTemplate(value: TextCardTemplate): Paper = if (value == template) this else copy(
        template = value,
        titlePlacement = value.placement(true),
        bodyPlacement = value.placement(false),
    )

    fun preview(board: BoardType, photo: Bitmap?, measurer: TextMeasurer): TextCardRenderer.Preview {
        val w = board.visibleWidth
        val h = board.visibleHeight
        val bitmap = when (template) {
            TextCardTemplate.PHOTO -> photo?.takeIf { it.width == w && it.height == h }
                ?: blankBitmap(w, h).apply { eraseColor(Color.WHITE) }
            TextCardTemplate.SOLID -> blankBitmap(w, h).apply { eraseColor(background.argb) }
            else -> return TextCardRenderer.render(board, template, title, body, titlePlacement, bodyPlacement, measurer)
        }
        return TextCardRenderer.Preview(bitmap, Rect.Zero, Rect.Zero, hasOverflow = false)
    }
}

private fun blankBitmap(width: Int, height: Int) =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

internal data class Element(
    val kind: Tool,
    val origin: IntOffset,
    val size: IntSize,
    val color: Ink,
    val weight: Int,
    val text: String = "",
    val fill: Ink? = null,
) {
    fun at(position: IntOffset, board: BoardType): Element = copy(
        origin = IntOffset(
            position.x.coerceIn(0, (board.visibleWidth - size.width).coerceAtLeast(0)),
            position.y.coerceIn(0, (board.visibleHeight - size.height).coerceAtLeast(0)),
        ),
    )

    fun contains(point: IntOffset, slop: Int = 0): Boolean {
        val dx = point.x + 0.5f - origin.x
        val dy = point.y + 0.5f - origin.y
        if (kind == Tool.CIRCLE) {
            val r = size.width / 2f
            return (dx - r) * (dx - r) + (dy - r) * (dy - r) <= (r + slop) * (r + slop)
        }
        return dx >= -slop && dy >= -slop && dx < size.width + slop && dy < size.height + slop
    }

    // A space or the hole of an O belongs to the layer below the text.
    fun coversGlyph(point: IntOffset): Boolean {
        val sample = blankBitmap(1, 1)
        return try {
            val canvas = Canvas(sample)
            canvas.translate(-point.x.toFloat(), -point.y.toFloat())
            draw(canvas)
            sample.getPixel(0, 0) != Color.TRANSPARENT
        } finally {
            sample.recycle()
        }
    }

    fun draw(canvas: Canvas) {
        val x = origin.x.toFloat()
        val y = origin.y.toFloat()
        val paint = Paint().apply { color = this@Element.color.argb }
        if (kind == Tool.TEXT) {
            paint.textSize = weight.toFloat()
            val top = y - paint.fontMetricsInt.ascent
            text.lines().forEachIndexed { i, line ->
                canvas.drawText(line, x, top + i * paint.fontSpacing, paint)
            }
            return
        }
        fun shape(inset: Float) {
            if (kind == Tool.CIRCLE) {
                val r = size.width / 2f
                canvas.drawCircle(x + r, y + r, r - inset, paint)
            } else {
                canvas.drawRect(x + inset, y + inset, x + size.width - inset, y + size.height - inset, paint)
            }
        }
        if (fill != null) {
            paint.color = fill.argb
            shape(0f)
        }
        paint.color = color.argb
        val stroke = minOf(weight, size.width / 2, size.height / 2).coerceAtLeast(1)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke.toFloat()
        shape(stroke / 2f)
    }

    companion object {
        fun label(text: String, position: IntOffset, color: Ink, fontSize: Int): Element {
            val paint = Paint().apply { textSize = fontSize.toFloat() }
            val lines = text.lines()
            val width = ceil(lines.maxOf(paint::measureText)).toInt().coerceAtLeast(1)
            val metrics = paint.fontMetricsInt
            val height = metrics.descent - metrics.ascent + ceil((lines.size - 1) * paint.fontSpacing).toInt()
            return Element(Tool.TEXT, position, IntSize(width, height), color, fontSize, text)
        }
    }
}

// The ink layer is immutable once committed. A new stroke only copies it once, on pointer down.
internal data class CanvasDocument(
    val board: BoardType,
    val paper: Paper = Paper(),
    val ink: Bitmap? = null,
    val elements: List<Element> = emptyList(),
) {
    fun render(base: Bitmap): Bitmap {
        val output = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        ink?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        elements.forEach { it.draw(canvas) }
        return output
    }

    fun writableInk(): Bitmap = ink?.copy(Bitmap.Config.ARGB_8888, true)
        ?: blankBitmap(board.visibleWidth, board.visibleHeight)

    fun replace(index: Int, element: Element): CanvasDocument =
        copy(elements = elements.toMutableList().apply { set(index, element) })

    fun fit(target: BoardType): CanvasDocument {
        if (board == target) return this
        val sx = target.visibleWidth.toFloat() / board.visibleWidth
        val sy = target.visibleHeight.toFloat() / board.visibleHeight
        val scaled = elements.map {
            val p = IntOffset((it.origin.x * sx).roundToInt(), (it.origin.y * sy).roundToInt())
            val scale = minOf(sx, sy)
            val weight = (it.weight * scale).roundToInt().coerceAtLeast(1)
            val resized = when (it.kind) {
                Tool.TEXT -> Element.label(it.text, p, it.color, weight)
                Tool.CIRCLE -> {
                    val d = (it.size.width * scale).roundToInt().coerceAtLeast(2)
                    it.copy(size = IntSize(d, d), weight = weight)
                }
                else -> it.copy(
                    size = IntSize(
                        (it.size.width * sx).roundToInt().coerceAtLeast(2),
                        (it.size.height * sy).roundToInt().coerceAtLeast(2),
                    ),
                    weight = weight,
                )
            }
            resized.at(p, target)
        }
        return copy(
            board = target,
            ink = ink?.let { Bitmap.createScaledBitmap(it, target.visibleWidth, target.visibleHeight, false) },
            elements = scaled,
        )
    }

    fun fillAt(base: Bitmap, point: IntOffset, color: Ink): CanvasDocument {
        // Filling a shape belongs to that shape, so dragging it never leaves its fill behind.
        val index = elements.indexOfLast { it.contains(point) && (it.kind != Tool.TEXT || it.coversGlyph(point)) }
        if (index >= 0) {
            val item = elements[index]
            return replace(index, if (item.kind == Tool.TEXT) item.copy(color = color) else item.copy(fill = color))
        }
        // Connectivity follows visible pixels, including glyphs and shape outlines.
        // Only the reached pixels are written to ink. Objects stay independently editable.
        val width = base.width
        val height = base.height
        val pixels = IntArray(width * height)
        val source = render(base)
        try {
            source.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            source.recycle()
        }
        val start = point.y * width + point.x
        if (pixels[start] == color.argb) return this
        val layer = writableInk()
        val paint = IntArray(pixels.size)
        layer.getPixels(paint, 0, width, 0, 0, width, height)
        floodFill(pixels, paint, width, start, color.argb)
        layer.setPixels(paint, 0, width, 0, 0, width, height)
        return copy(ink = layer)
    }
}

// Mark on enqueue. Even a completely empty panel needs at most one slot per pixel.
internal fun floodFill(source: IntArray, ink: IntArray, width: Int, start: Int, color: Int) {
    val target = source[start]
    if (target == color) return
    val queue = IntArray(source.size)
    var head = 0
    var tail = 0
    fun visit(i: Int) {
        if (source[i] == target) {
            source[i] = color
            ink[i] = color
            queue[tail++] = i
        }
    }
    visit(start)
    while (head < tail) {
        val i = queue[head++]
        if (i % width > 0) visit(i - 1)
        if (i % width < width - 1) visit(i + 1)
        if (i >= width) visit(i - width)
        if (i + width < source.size) visit(i + width)
    }
}
