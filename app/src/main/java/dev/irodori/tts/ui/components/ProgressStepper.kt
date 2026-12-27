package dev.irodori.tts.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import dev.irodori.tts.ui.theme.DesignTokens

private val pipeline = listOf("準備", "生成", "復号", "出力")

@Composable
fun ProgressStepper(
    progress: Float,
    stage: String,
    modifier: Modifier = Modifier,
) {
    val safeProgress = progress.coerceIn(0f, 1f)
    val current = when {
        stage.contains("出力") || stage.contains("完了") || stage.contains("確認") -> 3
        stage.contains("復号") -> 2
        stage.contains("生成") -> 1
        else -> 0
    }
    val steps = if (stage.contains("端末TTS")) listOf("準備", "読み上げ", "確認") else pipeline
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("音声を生成中")
            Spacer(Modifier.weight(1f))
            Text(
                text = "${(safeProgress * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            steps.forEachIndexed { index, _ ->
                val done = index < current
                val active = index == current
                StepDot(done = done, active = active)
                if (index != steps.lastIndex) {
                    val lineActive = done
                    val lineColor by animateColorAsState(
                        targetValue = if (lineActive) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        },
                        animationSpec = tween(300),
                        label = "stepLine$index",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(2.dp)
                            .background(lineColor, RoundedCornerShape(50)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { index, step ->
                Text(
                    text = step,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    color = if (index == current) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Text(
            text = stage.ifBlank { "準備中…" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StepDot(done: Boolean, active: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "stepPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "stepPulseValue",
    )
    val pulseAlpha by animateFloatAsState(
        targetValue = if (active) 0.26f else 0f,
        animationSpec = tween(250),
        label = "stepPulseAlpha",
    )
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        if (pulseAlpha > 0.01f) {
            Canvas(Modifier.size(22.dp).graphicsLayer { alpha = pulseAlpha }) {
                drawCircle(
                    color = scheme.primary,
                    radius = size.minDimension / 2f * pulse,
                )
            }
        }
        when {
            done -> Box(
                Modifier
                    .size(18.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(scheme.primary, scheme.tertiary.copy(alpha = 0.9f)),
                        ),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = scheme.onPrimary,
                )
            }

            active -> Box(
                Modifier
                    .size(11.dp)
                    .background(scheme.primary, CircleShape),
            )

            else -> Canvas(Modifier.size(18.dp)) {
                drawCircle(
                    color = scheme.outlineVariant,
                    radius = size.minDimension / 2f - 1.dp.toPx(),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.5.dp.toPx(),
                    ),
                )
            }
        }
    }
}
