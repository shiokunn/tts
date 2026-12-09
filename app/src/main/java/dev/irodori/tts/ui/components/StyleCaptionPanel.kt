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

/** Horizontal-pager page for the style / delivery caption. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleCaptionPanel(
    caption: String,
    onCaptionChange: (String) -> Unit,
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
            text = "話し方・感情・速さを自由に指定できます。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GlassTextField(
            value = caption,
            onValueChange = onCaptionChange,
            placeholder = "穏やかに、ゆっくりと話す",
            label = "Style Caption（話し方）",
            singleLine = false,
            minLines = 3,
            maxLines = 5,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TagCatalog.styleExamples.forEach { example ->
                GlassChip(
                    label = example,
                    selected = caption == example,
                    onClick = { onCaptionChange(example) },
                )
            }
        }
    }
}
