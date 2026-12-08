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
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import dev.irodori.tts.ui.theme.DesignTokens

private data class PipelineStep(val label: String, val threshold: Float)

private val Pipeline = listOf(
    PipelineStep("正規化", 0.04f),
    PipelineStep("分割", 0.09f),
    PipelineStep("条件", 0.17f),
    PipelineStep("参照", 0.25f),
    PipelineStep("拡散", 0.31f),
    PipelineStep("デコード", 0.73f),
    PipelineStep("出力", 0.88f),
)

/** Horizontal dot-and-line stepper for the stub pipeline. */
@Composable
fun ProgressStepper(
    progress: Float,
    stage: String,
    modifier: Modifier = Modifier,
) {
    val safeProgress = progress.coerceIn(0f, 1f)
    GlassCard(
        modifier = modifier,
        padding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("PIPELINE")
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
            Pipeline.forEachIndexed { index, step ->
                val done = safeProgress > step.threshold
                val active = !done &&
                    (index == 0 || safeProgress >= Pipeline[index - 1].threshold)
                StepDot(done = done, active = active)
                if (index != Pipeline.lastIndex) {
                    val lineActive = safeProgress > Pipeline[index + 1].threshold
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
            Pipeline.forEachIndexed { index, step ->
                val done = safeProgress > step.threshold
                Text(
                    text = step.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    color = if (done || safeProgress >= step.threshold) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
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
