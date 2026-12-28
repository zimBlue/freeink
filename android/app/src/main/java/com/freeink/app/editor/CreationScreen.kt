package com.freeink.app.editor

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.freeink.app.AppScreen
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import com.freeink.app.UploadStatus
import com.freeink.app.ble.BlePhase
import com.freeink.app.cards.TextCardTemplate

@Composable
internal fun CreationScreen(
    state: UiState,
    viewModel: FreeInkViewModel,
    activity: Activity,
    fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit,
) {
    val editor = viewModel.editor
    val page = editor.page
    val paper = page.paper
    val photoMode = paper.template == TextCardTemplate.PHOTO
    val base = remember(page.board, paper, state.previewBitmap) {
        paper.render(page.board, state.previewBitmap)
    }
    // The frame passed to BLE has no guides, handles or other editor chrome.
    val frame = remember(page, base, editor.strokeRevision) { page.render(base) }
    var noteDialog by rememberSaveable { mutableStateOf(false) }
    var textAt by rememberSaveable { mutableStateOf<android.graphics.Point?>(null) }
    var previewOnly by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.setExternalFlowActive(false)
        uri?.let(viewModel::loadImage)
    }
    val pickPhoto = {
        viewModel.setExternalFlowActive(true)
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val ready = !photoMode || (!state.preparingPhoto && state.previewBitmap != null)
    val connected = state.ble.phase == BlePhase.CONNECTED
    val mismatch = state.canvasPalette.isEmpty()
    val palette = state.canvasPalette
    val toggleFull = { onFullScreen(!fullScreen) }
    val showPreview = { previewOnly = true }
    val addText = { p: IntOffset -> textAt = android.graphics.Point(p.x, p.y) }

    if (fullScreen) {
        BackHandler {
            if (previewOnly) previewOnly = false else onFullScreen(false)
        }
        DisposableEffect(activity) {
            val window = activity.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val behavior = controller.systemBarsBehavior
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = behavior
            }
        }
    }

    val board: @Composable () -> Unit = {
        Artboard(frame, base, editor, fullScreen && previewOnly, ready && !mismatch, addText) {
            previewOnly = false
        }
    }
    val actions: @Composable () -> Unit = {
        BoardActions(state, editor, viewModel::selectBoard, fullScreen, toggleFull, showPreview)
    }
    val tools: @Composable () -> Unit = {
        ToolRack(editor, palette) { editor.selection?.let { addText(it.origin) } }
    }
    when {
        fullScreen && previewOnly -> Box(
            Modifier.fillMaxSize().background(Color(0xff17171a)).clickable { previewOnly = false },
            contentAlignment = Alignment.Center,
        ) { board() }
        fullScreen -> BoxWithConstraints(Modifier.fillMaxSize().displayCutoutPadding().padding(10.dp)) {
            if (maxWidth > maxHeight) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { board() }
                    Column(Modifier.width(310.dp).verticalScroll(rememberScrollState())) {
                        actions()
                        tools()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    actions()
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { board() }
                    tools()
                }
            }
        }
        else -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("FreeInk", fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.8).sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { viewModel.selectScreen(AppScreen.DEVICE) }) {
                    Icon(if (connected) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth, null, Modifier.size(18.dp))
                    Text(if (connected) " 已连接" else " 连接设备")
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = { viewModel.sendCanvas(frame) },
                    enabled = state.canSendCanvas && ready,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(17.dp))
                    Text(" 发送")
                }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                if (state.uploadActive) UploadStatus(state, viewModel)
                if (mismatch || state.ble.inBootloader) {
                    Text(
                        if (mismatch) "暂不支持此设备的分辨率或颜色格式" else "设备处于恢复模式，无法发送",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Presets(editor, palette, state.previewBitmap, { noteDialog = true }, pickPhoto)
                actions()
                board()
                Spacer(Modifier.height(10.dp))
                tools()
                if (photoMode) PhotoOptions(state, viewModel)
            }
        }
    }

    if (noteDialog) {
        NoteDialog(page, onDismiss = { noteDialog = false }) {
            editor.changePaper(it)
            noteDialog = false
        }
    }
    textAt?.let { position ->
        LetteringDialog(editor, IntOffset(position.x, position.y), onDismiss = { textAt = null })
    }
}

@Composable
private fun Artboard(
    frame: Bitmap,
    base: Bitmap,
    editor: CanvasEditor,
    preview: Boolean,
    editable: Boolean,
    onText: (IntOffset) -> Unit,
    leavePreview: () -> Unit,
) {
    val width = frame.width
    val height = frame.height
    val image = frame.asImageBitmap()
    val gestures = when {
        preview -> Modifier.clickable(onClickLabel = "返回编辑", onClick = leavePreview)
        !editable -> Modifier
        else -> Modifier.pointerInput(editor, base) {
            fun pixel(point: Offset) = IntOffset(
                (point.x * width / size.width).toInt().coerceIn(0, width - 1),
                (point.y * height / size.height).toInt().coerceIn(0, height - 1),
            )
            try {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val start = pixel(down.position)
                    val writing = editor.tool == Tool.TEXT
                    if (!writing) editor.begin(start, base)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            editor.cancelGesture()
                            break
                        }
                        change.consume()
                        if (!writing) editor.drag(pixel(change.position))
                        if (!change.pressed) {
                            if (writing) onText(start) else editor.finish()
                            break
                        }
                    }
                }
            } finally {
                editor.cancelGesture()
            }
        }
    }
    Canvas(
        Modifier.aspectRatio(width.toFloat() / height)
            .semantics { contentDescription = "创作画布 ${width}×$height" }
            .then(gestures),
    ) {
        drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None)
        if (preview) return@Canvas
        val sx = size.width / width
        val sy = size.height / height
        val grid = editor.grid
        if (grid > 0) {
            val guide = if (grid == 1) Color(0x384b91bd) else Color(0x664b91bd)
            for (x in grid until width step grid) drawLine(guide, Offset(x * sx, 0f), Offset(x * sx, size.height))
            for (y in grid until height step grid) drawLine(guide, Offset(0f, y * sy), Offset(size.width, y * sy))
        }
        drawRect(Color(0x55333237), style = Stroke(1.dp.toPx()))
        editor.selection?.let { item ->
            val gap = 2.dp.toPx()
            val origin = Offset(item.origin.x * sx - gap, item.origin.y * sy - gap)
            val box = Size(item.size.width * sx + 2 * gap, item.size.height * sy + 2 * gap)
            val dash = PathEffect.dashPathEffect(floatArrayOf(2 * gap, gap))
            drawRect(Color.White, origin, box, style = Stroke(1.5.dp.toPx()))
            drawRect(Color(0xff0875dc), origin, box, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
        }
    }
}
