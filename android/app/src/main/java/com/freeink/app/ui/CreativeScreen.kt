package com.freeink.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.freeink.app.AppScreen
import com.freeink.app.BoardType
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import com.freeink.app.UploadStatus
import com.freeink.app.ble.BlePhase

internal enum class ArtworkInk(val label: String, val color: Color) {
    BLACK("黑色", Color.Black),
    RED("红色", Color(0xFFC80000)),
    WHITE("白色", Color.White),
}

@Composable
internal fun CreativeScreen(state: UiState, viewModel: FreeInkViewModel) {
    val drawing = state.screen == AppScreen.DRAWING
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = if (drawing) 1 else 0) {
            Tab(
                selected = !drawing,
                onClick = { viewModel.selectScreen(AppScreen.TEXT) },
                text = { Text("便签") },
            )
            Tab(
                selected = drawing,
                onClick = { viewModel.selectScreen(AppScreen.DRAWING) },
                text = { Text("画板") },
            )
        }
        if (drawing) {
            DrawingScreen(state, viewModel)
        } else {
            TextEditorScreen(state, viewModel)
        }
    }
}

@Composable
internal fun ArtworkBoardPicker(state: UiState, onSelect: (BoardType) -> Unit) {
    if (state.ble.phase != BlePhase.CONNECTED) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoardType.entries.forEach { board ->
                FilterChip(
                    selected = state.board == board,
                    onClick = { onSelect(board) },
                    enabled = !state.connectionBusy,
                    label = { Text(board.label) },
                )
            }
        }
    } else {
        Text(
            "${state.board.label} · ${state.board.visibleWidth} × ${state.board.visibleHeight}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun ArtworkSend(
    state: UiState,
    viewModel: FreeInkViewModel,
    source: AppScreen,
    canSend: Boolean,
    onSend: () -> Unit,
) {
    Button(
        onClick = onSend,
        enabled = state.displayAvailable && canSend,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("发送到墨水屏")
    }
    if (state.uploadSource == source.name) {
        UploadStatus(state, viewModel)
    }
    if (state.ble.phase != BlePhase.CONNECTED) {
        Text("连接墨水屏后可发送。", style = MaterialTheme.typography.bodySmall)
    }
}
