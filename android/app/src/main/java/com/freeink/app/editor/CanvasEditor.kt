package com.freeink.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.freeink.app.BoardType
import com.freeink.app.cards.TextCardTemplate
import kotlin.math.abs

/** All coordinates, including drag deltas, are visible panel pixels. */
internal class CanvasEditor(initialBoard: BoardType) {
    private var saved = CanvasDocument(initialBoard)
    private var past by mutableStateOf(emptyList<CanvasDocument>())
    private var future by mutableStateOf(emptyList<CanvasDocument>())
    var page by mutableStateOf(saved)
        private set
    var tool by mutableStateOf(Tool.MOVE)
        private set
    var color by mutableStateOf(Ink.BLACK)
        private set
    var weight by mutableIntStateOf(3)
    var grid by mutableIntStateOf(0)
    var selected by mutableIntStateOf(-1)
        private set
    val selection get() = page.elements.getOrNull(selected)
    val canClear get() = page.ink != null || page.elements.isNotEmpty() ||
        page.paper.title.isNotEmpty() || page.paper.body.isNotEmpty()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    // The bitmap of a stroke changes in place until lift-off.
    var strokeRevision by mutableIntStateOf(0)
        private set
    private var beforeGesture: CanvasDocument? = null
    private var start = IntOffset.Zero
    private var last = IntOffset.Zero

    fun setBoard(target: BoardType) {
        if (target == page.board) return
        cancelGesture()
        // Always scale the last actual edit, avoiding quality loss when toggling previews.
        page = saved.fit(target)
        selected = -1
    }

    private fun commit(next: CanvasDocument) {
        if (next == saved) return
        past = past.takeLast(23) + saved
        future = emptyList()
        saved = next
        page = next
    }

    fun undo() {
        if (!canUndo) return
        cancelGesture()
        future = future + saved
        saved = past.last()
        past = past.dropLast(1)
        page = saved.fit(page.board)
        selected = -1
    }

    fun redo() {
        if (!canRedo) return
        cancelGesture()
        past = past + saved
        saved = future.last()
        future = future.dropLast(1)
        page = saved.fit(page.board)
        selected = -1
    }

    fun changePaper(paper: Paper) {
        cancelGesture()
        selected = -1
        if (paper.background == color && paper.template == TextCardTemplate.SOLID) {
            color = if (color == Ink.BLACK) Ink.WHITE else Ink.BLACK
        }
        commit(page.copy(paper = paper))
    }

    fun clear() {
        cancelGesture()
        if (!canClear) return
        selected = -1
        commit(CanvasDocument(page.board, Paper(template = page.paper.template, background = page.paper.background)))
    }

    fun use(tool: Tool) {
        cancelGesture()
        selected = -1
        this.tool = tool
    }

    fun choose(ink: Ink) {
        color = ink
        selection?.let { commit(page.replace(selected, it.copy(color = ink))) }
    }

    fun delete() {
        if (selection == null) return
        commit(page.copy(elements = page.elements.filterIndexed { index, _ -> index != selected }))
        selected = -1
    }

    fun nudge(dx: Int, dy: Int) {
        val item = selection ?: return
        commit(page.replace(selected, item.at(item.origin + IntOffset(dx, dy), page.board)))
    }

    fun putText(item: Element) {
        val placed = item.at(item.origin, page.board)
        if (selection?.kind == Tool.TEXT) {
            commit(page.replace(selected, placed))
        } else {
            commit(page.copy(elements = page.elements + placed))
            selected = page.elements.lastIndex
        }
        tool = Tool.MOVE
        color = item.color
    }

    fun begin(p: IntOffset, base: Bitmap) {
        start = p
        last = p
        beforeGesture = page
        when (tool) {
            Tool.MOVE -> {
                selected = page.elements.indexOfLast { it.contains(p, 3) }
                selection?.let { color = it.color }
            }
            Tool.PEN -> {
                page = page.copy(ink = page.writableInk())
                stroke(p)
            }
            Tool.FILL -> page = page.fillAt(base, p, color)
            Tool.RECT, Tool.CIRCLE -> showShape(p)
            Tool.TEXT -> Unit // The UI opens a text dialog for this tool.
        }
    }

    fun drag(p: IntOffset) {
        val original = beforeGesture ?: return
        if (last == p) return
        when (tool) {
            Tool.MOVE -> original.elements.getOrNull(selected)?.let {
                page = original.replace(selected, it.at(it.origin + (p - start), page.board))
            }
            Tool.PEN -> stroke(p)
            Tool.RECT, Tool.CIRCLE -> showShape(p)
            else -> Unit
        }
        last = p
    }

    private fun stroke(p: IntOffset) {
        val paint = Paint().apply {
            color = this@CanvasEditor.color.argb
            strokeWidth = weight.toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        val canvas = Canvas(page.ink!!)
        if (last == p) {
            canvas.drawPoint(p.x + 0.5f, p.y + 0.5f, paint)
        } else {
            canvas.drawLine(last.x + 0.5f, last.y + 0.5f, p.x + 0.5f, p.y + 0.5f, paint)
        }
        strokeRevision++
    }

    private fun showShape(p: IntOffset) {
        val original = beforeGesture ?: return
        val dx = abs(p.x - start.x)
        val dy = abs(p.y - start.y)
        val tap = maxOf(dx, dy) < 3
        val side = if (tap) page.board.visibleHeight / 4 else minOf(maxOf(dx, dy) + 1, page.board.visibleHeight)
        val size = when {
            tool == Tool.CIRCLE -> IntSize(side, side)
            tap -> IntSize(side * 3 / 2, side)
            else -> IntSize(maxOf(2, dx + 1), maxOf(2, dy + 1))
        }
        val origin = if (tap) {
            start - IntOffset(size.width / 2, size.height / 2)
        } else {
            start - IntOffset(if (p.x < start.x) size.width - 1 else 0, if (p.y < start.y) size.height - 1 else 0)
        }
        val item = Element(tool, origin, size, color, weight).at(origin, page.board)
        page = original.copy(elements = original.elements + item)
        selected = page.elements.lastIndex
    }

    fun finish() {
        val original = beforeGesture ?: return
        beforeGesture = null
        if (tool == Tool.CIRCLE || tool == Tool.RECT) tool = Tool.MOVE
        if (page != original) commit(page)
    }

    fun cancelGesture() {
        beforeGesture?.let { page = it }
        beforeGesture = null
        if (selected !in page.elements.indices) selected = -1
    }
}
