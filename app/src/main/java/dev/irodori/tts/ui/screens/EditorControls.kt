package dev.irodori.tts.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable

@Composable
internal fun EditHistoryButtons(canUndo: Boolean, canRedo: Boolean, undo: () -> Unit, redo: () -> Unit) {
    IconButton(onClick = undo, enabled = canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "元に戻す") }
    IconButton(onClick = redo, enabled = canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "やり直す") }
}
