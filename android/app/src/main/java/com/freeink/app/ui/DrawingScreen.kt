package com.freeink.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.freeink.app.AppScreen
import com.freeink.app.BoardType
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Canvas as BitmapCanvas

private data class DrawingBrush(val color: Color, val width: Float)

private data class DrawingStroke(val points: List<Offset>, val brush: DrawingBrush)

internal class DrawingBoard {
    var pen by mutableStateOf(ArtworkInk.BLACK)
    var penWidth by mutableStateOf(4f)
    private var strokes by mutableStateOf<List<DrawingStroke>>(emptyList())
    private val undoHistory = mutableStateListOf<List<DrawingStroke>>()
    private val redoHistory = mutableStateListOf<List<DrawingStroke>>()
    private val points = mutableStateListOf<Offset>()
    private var brush by mutableStateOf<DrawingBrush?>(null)

    val hasDrawing: Boolean get() = strokes.isNotEmpty()
    val isDrawing: Boolean get() = brush != null
    val canUndo: Boolean get() = undoHistory.isNotEmpty()
    val canRedo: Boolean get() = redoHistory.isNotEmpty()

    fun start(point: Offset) {
        points.clear()
        points += point
        brush = DrawingBrush(pen.color, penWidth)
    }

    fun extend(point: Offset) {
        if (point != points.lastOrNull()) points += point
    }

    fun finish() {
        val currentBrush = brush ?: return
        update(strokes + DrawingStroke(points.toList(), currentBrush))
        cancel()
    }

    fun cancel() {
        points.clear()
        brush = null
    }

    fun clear() {
        if (hasDrawing) update(emptyList())
    }

    fun undo() {
        if (!canUndo) return
        redoHistory += strokes
        strokes = undoHistory.removeAt(undoHistory.lastIndex)
    }

    fun redo() {
        if (!canRedo) return
        undoHistory += strokes
        strokes = redoHistory.removeAt(redoHistory.lastIndex)
    }

    private fun update(value: List<DrawingStroke>) {
        undoHistory += strokes
        redoHistory.clear()
        strokes = value
    }

    fun drawOn(scope: DrawScope, board: BoardType) = with(scope) {
        drawRect(Color.White)
        val widthScale = size.width / board.visibleWidth
        clipRect {
            for (stroke in strokes) drawStroke(stroke.points, stroke.brush, widthScale)
            brush?.let { drawStroke(points, it, widthScale) }
        }
    }

    fun toBitmap(board: BoardType): Bitmap {
        val bitmap = Bitmap.createBitmap(board.visibleWidth, board.visibleHeight, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            BitmapCanvas(bitmap.asImageBitmap()),
            Size(board.visibleWidth.toFloat(), board.visibleHeight.toFloat()),
        ) {
            drawOn(this, board)
        }
        return bitmap
    }

    private fun DrawScope.drawStroke(points: List<Offset>, brush: DrawingBrush, widthScale: Float) {
        val first = points.firstOrNull() ?: return
        val width = brush.width * widthScale
        val start = Offset(first.x * size.width, first.y * size.height)
        if (points.size == 1) {
            drawCircle(brush.color, radius = width / 2f, center = start)
            return
        }
        val path = Path()
        path.moveTo(start.x, start.y)
        for (index in 1 until points.size) {
            val point = points[index]
            path.lineTo(point.x * size.width, point.y * size.height)
        }
        drawPath(path, brush.color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DrawingScreen(state: UiState, viewModel: FreeInkViewModel) {
    val board = state.board
    val drawing = viewModel.drawingBoard

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ArtworkBoardPicker(state, viewModel::selectBoard)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(board.visibleWidth.toFloat() / board.visibleHeight)
                .border(1.dp, MaterialTheme.colorScheme.outline)
                .semantics { contentDescription = "墨水屏画布" }
                .pointerInput(drawing, board) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (size.width == 0 || size.height == 0) return@awaitEachGesture
                        drawing.start(down.position.toCanvasFraction(size))
                        down.consume()
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                drawing.extend(change.position.toCanvasFraction(size))
                                change.consume()
                                if (!change.pressed) {
                                    drawing.finish()
                                    break
                                }
                            }
                        } finally {
                            drawing.cancel()
                        }
                    }
                },
        ) {
            drawing.drawOn(this, board)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArtworkInk.entries.forEach { ink ->
                FilterChip(
                    selected = drawing.pen == ink,
                    onClick = { drawing.pen = ink },
                    label = { Text(if (ink == ArtworkInk.WHITE) "橡皮" else "${ink.label}笔") },
                )
            }
        }
        Text("笔宽 ${drawing.penWidth.roundToInt()} px", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = drawing.penWidth,
            onValueChange = { drawing.penWidth = it.roundToInt().toFloat() },
            valueRange = 1f..20f,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = drawing::undo, enabled = drawing.canUndo && !drawing.isDrawing) {
                Text("撤销")
            }
            OutlinedButton(onClick = drawing::redo, enabled = drawing.canRedo && !drawing.isDrawing) {
                Text("重做")
            }
            OutlinedButton(onClick = drawing::clear, enabled = drawing.hasDrawing && !drawing.isDrawing) {
                Text("清空画板")
            }
        }
        ArtworkSend(state, viewModel, AppScreen.DRAWING, canSend = drawing.hasDrawing && !drawing.isDrawing) {
            viewModel.sendArtwork(drawing.toBitmap(board), board, AppScreen.DRAWING)
        }
    }
}

private fun Offset.toCanvasFraction(size: IntSize): Offset =
    Offset((x / size.width).coerceIn(0f, 1f), (y / size.height).coerceIn(0f, 1f))
