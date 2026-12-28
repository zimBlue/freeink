package com.freeink.app.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import kotlin.math.roundToInt

@Composable
internal fun LetteringDialog(editor: CanvasEditor, position: IntOffset, onDismiss: () -> Unit) {
    val selection = editor.selection
    val board = editor.page.board
    var content by rememberSaveable { mutableStateOf(selection?.text.orEmpty()) }
    var size by rememberSaveable { mutableIntStateOf(selection?.weight ?: board.visibleWidth / 14) }
    val item = remember(content, size, position) { Element.label(content, position, editor.color, size) }
    val fits = item.size.width <= board.visibleWidth && item.size.height <= board.visibleHeight
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selection == null) "添加文字" else "编辑文字") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(content, { content = it }, label = { Text("文字内容") }, maxLines = 5)
                Text("字号  $size px")
                Slider(size.toFloat(), { size = it.roundToInt() }, valueRange = 6f..96f)
                if (!fits) Text("文字超出画布，请换行或缩小字号", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { editor.putText(item); onDismiss() }, enabled = content.isNotBlank() && fits) {
                Text("确定")
            }
        },
        dismissButton = { FilledTonalButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun Setting(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
internal fun PhotoOptions(state: UiState, viewModel: FreeInkViewModel) {
    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val padding = PaddingValues(horizontal = 4.dp)
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(rotate = (state.rotate + 90) % 360) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("旋转 90°") }
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(mirrorX = !state.mirrorX) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("水平镜像") }
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(mirrorY = !state.mirrorY) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("垂直镜像") }
    }
    Text("黑白阈值 ${state.threshold.toInt()}")
    Slider(state.threshold, { viewModel.updateImageOptions(threshold = it) }, valueRange = 0f..255f)
    Text("红色阈值 ${state.redThreshold.toInt()}")
    Slider(state.redThreshold, { viewModel.updateImageOptions(redThreshold = it) }, valueRange = 0f..255f)
    Setting("Bayer 抖动", state.dither) { viewModel.updateImageOptions(dither = it) }
    Setting("拉伸填充", state.stretch) { viewModel.updateImageOptions(stretch = it) }
}
