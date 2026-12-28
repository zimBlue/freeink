package com.freeink.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freeink.app.AppScreen
import com.freeink.app.BoardType
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import com.freeink.app.cards.TextBoxPlacement
import com.freeink.app.cards.TextCardDraft
import com.freeink.app.cards.TextCardRenderer
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.toCardText
import com.mohamedrejeb.richeditor.model.RichTextState
import com.mohamedrejeb.richeditor.ui.material3.OutlinedRichTextEditor
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun TextEditorScreen(state: UiState, viewModel: FreeInkViewModel) {
    val draft = viewModel.noteDraft
    val board = state.board
    var editingTitle by rememberSaveable { mutableStateOf(true) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var fontSizeSelection by remember { mutableStateOf<TextRange?>(null) }
    val editor = if (editingTitle) draft.title else draft.body
    val placement = if (editingTitle) draft.titlePlacement else draft.bodyPlacement
    val blockName = if (editingTitle) "标题" else "正文"
    val fontSize = TextCardRenderer.defaultFontSize(board, editingTitle)
    val currentStyle = editor.currentSpanStyle
    val shownFontSize = if (currentStyle.fontSize.isSp) currentStyle.fontSize.value.roundToInt() else fontSize
    val selectedColor = currentStyle.color.takeUnless { it == Color.Unspecified }
        ?: TextCardRenderer.defaultColor(draft.template, editingTitle)
    val bold = currentStyle.fontWeight == FontWeight.Bold || (currentStyle.fontWeight == null && editingTitle)
    val italic = currentStyle.fontStyle == FontStyle.Italic

    val title = draft.title.toCardText()
    val body = draft.body.toCardText()
    val measurer = rememberTextMeasurer()
    val preview = remember(board, draft.template, title, body, draft.titlePlacement, draft.bodyPlacement, measurer) {
        TextCardRenderer.render(board, draft.template, title, body, draft.titlePlacement, draft.bodyPlacement, measurer)
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val heightLimit = minOf(maxHeight * 0.45f, if (keyboardVisible) 90.dp else 230.dp)
        Column {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                NotePreview(
                    board, preview, draft, editingTitle, moving,
                    modifier = Modifier.widthIn(max = heightLimit * (board.visibleWidth.toFloat() / board.visibleHeight)),
                )
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArtworkBoardPicker(state, viewModel::selectBoard)
                if (preview.hasOverflow) {
                    Text(
                        "有文字超出画布。可以缩小字号、加宽文本框或移动位置。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextCardTemplate.entries.forEach { template ->
                        FilterChip(
                            selected = draft.template == template,
                            onClick = { draft.selectTemplate(template) },
                            label = { Text(template.label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = editingTitle, onClick = { editingTitle = true }, label = { Text("标题") })
                    FilterChip(selected = !editingTitle, onClick = { editingTitle = false }, label = { Text("正文") })
                    FilterChip(selected = moving, onClick = { moving = !moving }, label = { Text("调整位置") })
                }
                if (moving) {
                    Text("拖动预览可移动$blockName，也可用滑块微调。", style = MaterialTheme.typography.bodySmall)
                    PlacementControls(board, placement) { draft.setPlacement(editingTitle, it) }
                }
                key(editingTitle) {
                    OutlinedRichTextEditor(
                        state = editor,
                        label = { Text(blockName) },
                        placeholder = { Text("输入$blockName") },
                        textStyle = TextStyle(
                            fontSize = fontSize.sp,
                            fontWeight = if (editingTitle) FontWeight.Bold else FontWeight.Normal,
                            textAlign = placement.align,
                        ),
                        minLines = if (editingTitle) 1 else 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("选中文字可单独设置样式，未选中时应用到整块。", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { fontSizeSelection = editor.selection }) {
                        Text("字号 $shownFontSize px")
                    }
                    FilterChip(
                        selected = bold,
                        onClick = {
                            editor.format(SpanStyle(fontWeight = if (bold) FontWeight.Normal else FontWeight.Bold))
                        },
                        label = { Text("粗体", fontWeight = FontWeight.Bold) },
                    )
                    FilterChip(
                        selected = italic,
                        onClick = {
                            editor.format(SpanStyle(fontStyle = if (italic) FontStyle.Normal else FontStyle.Italic))
                        },
                        label = { Text("斜体", fontStyle = FontStyle.Italic) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArtworkInk.entries.forEach { ink ->
                        FilterChip(
                            selected = selectedColor == ink.color,
                            onClick = {
                                editor.format(
                                    SpanStyle(
                                        color = ink.color,
                                        background = if (ink == ArtworkInk.WHITE) Color.DarkGray else Color.Transparent,
                                    ),
                                )
                            },
                            label = { Text(ink.label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val alignments = listOf(TextAlign.Left to "左对齐", TextAlign.Center to "居中", TextAlign.Right to "右对齐")
                    for ((alignment, label) in alignments) {
                        FilterChip(
                            selected = placement.align == alignment,
                            onClick = { draft.setPlacement(editingTitle, placement.copy(align = alignment)) },
                            label = { Text(label) },
                        )
                    }
                }
                ArtworkSend(
                    state,
                    viewModel,
                    source = AppScreen.TEXT,
                    canSend = (title.isNotBlank() || body.isNotBlank()) && !preview.hasOverflow,
                ) { viewModel.sendArtwork(preview.bitmap, board, AppScreen.TEXT) }
            }
        }
    }
    fontSizeSelection?.let { selection ->
        FontSizeDialog(
            currentSize = shownFontSize,
            maxSize = board.visibleHeight,
            onApply = { editor.format(SpanStyle(fontSize = it.sp), selection) },
            onDismiss = { fontSizeSelection = null },
        )
    }
}

private fun RichTextState.format(style: SpanStyle, range: TextRange = selection) {
    if (!range.collapsed) {
        addSpanStyle(style, range)
        return
    }
    if (annotatedString.isNotEmpty()) {
        addSpanStyle(style, TextRange(0, annotatedString.length))
    }
    addSpanStyle(style)
}

@Composable
private fun NotePreview(
    board: BoardType,
    preview: TextCardRenderer.Preview,
    draft: TextCardDraft,
    editingTitle: Boolean,
    moving: Boolean,
    modifier: Modifier = Modifier,
) {
    val outline = MaterialTheme.colorScheme.outline
    val guideColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(board.visibleWidth.toFloat() / board.visibleHeight)
            .border(1.dp, outline)
            .clipToBounds(),
    ) {
        Image(
            bitmap = preview.bitmap.asImageBitmap(),
            contentDescription = "便签上屏预览",
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
        )
        if (moving) {
            val bounds = if (editingTitle) preview.titleBounds else preview.bodyBounds
            Canvas(
                Modifier.matchParentSize().pointerInput(draft, editingTitle) {
                    detectDragGestures { change, amount ->
                        change.consume()
                        val box = if (editingTitle) draft.titlePlacement else draft.bodyPlacement
                        draft.setPlacement(
                            editingTitle,
                            box.copy(left = box.left + amount.x / size.width, top = box.top + amount.y / size.height),
                        )
                    }
                },
            ) {
                val horizontalScale = size.width / board.visibleWidth
                val verticalScale = size.height / board.visibleHeight
                drawRect(
                    color = guideColor,
                    topLeft = Offset(bounds.left * horizontalScale, bounds.top * verticalScale),
                    size = Size(bounds.width * horizontalScale, bounds.height * verticalScale),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun PlacementControls(board: BoardType, placement: TextBoxPlacement, onChange: (TextBoxPlacement) -> Unit) {
    val width = board.visibleWidth.toFloat()
    val height = board.visibleHeight.toFloat()
    val maxLeft = 1f - placement.width
    Text("水平位置 ${(placement.left * width).roundToInt()} px", style = MaterialTheme.typography.bodySmall)
    Slider(
        value = placement.left,
        onValueChange = { onChange(placement.copy(left = it)) },
        valueRange = 0f..maxLeft.coerceAtLeast(0.01f),
        enabled = maxLeft > 0f,
    )
    Text("垂直位置 ${(placement.top * height).roundToInt()} px", style = MaterialTheme.typography.bodySmall)
    Slider(
        value = placement.top,
        onValueChange = { onChange(placement.copy(top = it)) },
        valueRange = 0f..0.98f,
    )
    Text("文本宽度 ${(placement.width * width).roundToInt()} px", style = MaterialTheme.typography.bodySmall)
    Slider(
        value = placement.width,
        onValueChange = { onChange(placement.copy(width = it)) },
        valueRange = TextBoxPlacement.MIN_WIDTH..1f,
    )
}

@Composable
private fun FontSizeDialog(currentSize: Int, maxSize: Int, onApply: (Int) -> Unit, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(currentSize.toString()) }
    val size = input.toIntOrNull()?.takeIf { it in 1..maxSize }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置字号") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("字号（1–$maxSize px）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                isError = input.isNotEmpty() && size == null,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    size?.let(onApply)
                    onDismiss()
                },
                enabled = size != null,
            ) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
