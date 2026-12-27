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
import dev.irodori.tts.core.TagPlacement
import dev.irodori.tts.core.PlacementKind
import dev.irodori.tts.core.PlacementStatus
import dev.irodori.tts.ui.TagCatalog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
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
    body: String,
    placements: List<TagPlacement>,
    globals: List<String>,
    segments: List<String>,
    onDismiss: () -> Unit,
    onContinue: (() -> Unit)? = null,
) {
    var internalText by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val active = if (tagsSkipped) emptyList() else placements.filter { it.status == PlacementStatus.ACTIVE }
    val globalLabels = if (tagsSkipped) emptyList() else globals.map { TagCatalog.inlineDisplayName(it) }
    val bodyLabels = if (tagsSkipped) emptyList() else active.sortedBy { it.start }.map {
        if (it.kind == PlacementKind.SCOPE) TagCatalog.scopeDisplayName(it.payload) else TagCatalog.inlineDisplayName(it.payload)
    }
    val tagCount = globalLabels.size + bodyLabels.size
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
            SectionLabel("生成内容の確認")
            Text(
                "本文 ${body.length}文字 · タグ込み ${prompt.length}文字 · タグ $tagCount · ${segments.size}分割",
                style = MaterialTheme.typography.labelMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("読み上げ文", { internalText = false }, Modifier.weight(1f), accent = !internalText)
                GlassButton("内部テキスト", { internalText = true }, Modifier.weight(1f), accent = internalText)
            }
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
            if (!internalText) {
                val bg = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.19f)
                val markerColors = MaterialTheme.colorScheme.primary
                val inline = active.filter {
                    it.kind == PlacementKind.INLINE && it.start in 0..body.length
                }.sortedWith(compareBy<TagPlacement> { it.start }.thenBy { it.id })
                val scopes = active.filter {
                    it.kind == PlacementKind.SCOPE && it.start >= 0 && it.end <= body.length && it.start < it.end
                }
                SelectionContainer {
                    Text(buildAnnotatedString {
                        val before = IntArray(body.length + 1)
                        val after = IntArray(body.length + 1)
                        for (offset in 0..body.length) {
                            before[offset] = length
                            inline.filter { it.start == offset }.forEach { placement ->
                                val label = TagCatalog.inlineDisplayName(placement.payload)
                                val start = length
                                append("〔$label〕")
                                addStyle(
                                    SpanStyle(
                                        color = markerColors,
                                        background = bg,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    start,
                                    length,
                                )
                            }
                            after[offset] = length
                            if (offset < body.length) append(body[offset])
                        }
                        scopes.forEach { placement ->
                            addStyle(SpanStyle(background = bg), after[placement.start], before[placement.end])
                        }
                    }, style = MaterialTheme.typography.bodyLarge)
                }
                if (globalLabels.isNotEmpty()) {
                    Text("全体タグ: ${globalLabels.joinToString(" · ")}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                if (bodyLabels.isNotEmpty()) {
                    Text("本文タグ: ${bodyLabels.joinToString(" · ")}", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                }
            } else {
            GlassCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    SectionLabel("生成要求・タグ込み")
                    Spacer(Modifier.weight(1f))
                    GlassPill(text = "タグ込み ${prompt.length} 文字")
                }
                SelectionContainer {
                    Text(
                        text = prompt.ifEmpty { "（本文が空です）" },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "分割を閉じる" else "エンジン入力を表示（${segments.size}分割）") }
            if (expanded) {
            Text(
                text = "speech.cppでは140文字を目安に分割し、全体タグと範囲タグを再付与します。時間上限を超える区間は生成時に再分割します。端末TTSではタグを除きます。",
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
