package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.irodori.tts.engine.TextSegmenter
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.SectionLabel

/**
 * Optional preview of the exact final prompt and the TextSegmenter split preview.
 * Shown only when the user asks for it; normal flow goes straight to STEP3.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagPreviewSheet(
    prompt: String,
    tagsSkipped: Boolean,
    legacyUnsupportedTags: Boolean,
    segmentCountBefore: Int = 0,
    onDismiss: () -> Unit,
    onContinue: (() -> Unit)? = null,
) {
    val segments = rememberSegments(prompt, segmentCountBefore)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionLabel("最終テキスト確認（任意）")
            if (tagsSkipped) {
                Text(
                    text = "タグを使わず進むが選択されています。本文だけを読み上げます（配置済みタグは保持されます）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (legacyUnsupportedTags) {
                Text(
                    text = "未対応タグ（入れ子・未閉じ・未対応構文）は本文内にそのまま保持しています。削除・変換はしていません。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            GlassCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    SectionLabel("生成に渡すテキスト")
                    Spacer(Modifier.weight(1f))
                    GlassPill(text = "${prompt.length} 文字")
                }
                SelectionContainer {
                    Text(
                        text = prompt.ifEmpty { "（本文が空です）" },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                SectionLabel("分割プレビュー")
                Spacer(Modifier.weight(1f))
                GlassPill(text = "${segments.size} 分割", accent = true)
            }
            Text(
                text = "140字上限で文単位に分割します。スコープタグは分割境界で閉じ、次の先頭で再開されます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            segments.forEachIndexed { index, segment ->
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    padding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                ) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            text = "分割 ${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.weight(1f))
                        GlassPill(text = "${segment.length} 文字")
                    }
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Text(
                            text = segment,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    label = "閉じる",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                if (onContinue != null) {
                    GlassButton(
                        label = "この内容で次へ",
                        onClick = onContinue,
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun rememberSegments(prompt: String, segmentCountBefore: Int): List<String> {
    // Prompt is usually short; recompute only when it changes or the caller's revision changes.
    return androidx.compose.runtime.remember(prompt, segmentCountBefore) {
        TextSegmenter.split(prompt)
    }
}
