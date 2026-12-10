package dev.irodori.tts.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.TagCatalog

/**
 * Horizontal-pager page for the voice caption. Kept independent from the screen so the
 * caption controls can be swiped without moving the rest of the composer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceCaptionPanel(
    caption: String,
    onCaptionChange: (String) -> Unit,
    referenceName: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "声の質感を自由に指定できます。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GlassTextField(
            value = caption,
            onValueChange = onCaptionChange,
            placeholder = "落ち着いた低めの声の男性",
            label = "Voice Caption（声質）",
            singleLine = false,
            minLines = 3,
            maxLines = 5,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TagCatalog.voiceExamples.forEach { example ->
                GlassChip(
                    label = example,
                    selected = caption == example,
                    onClick = { onCaptionChange(example) },
                )
            }
        }
        if (referenceName != null) {
            Text(
                text = "参照音声「$referenceName」が設定されています。\n参照音声と Voice Caption は同時に指定できません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
