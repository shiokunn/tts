package dev.irodori.tts.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.theme.DesignTokens

enum class LiquidButtonState { Idle, Generating, Done }

/**
 * The main generation action. Morphs between call-to-action, progress ring with dancing
 * bars, and a completed checkmark with a shared content animation.
 */
@Composable
fun LiquidGenerateButton(
    state: LiquidButtonState,
    progress: Float,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(DesignTokens.ButtonCorner)
    val background = if (enabled) {
        Brush.linearGradient(
            listOf(
                scheme.primary,
                scheme.primary.copy(alpha = 0.9f),
                scheme.secondary.copy(alpha = 0.86f),
                scheme.tertiary.copy(alpha = 0.8f),
            ),
        )
    } else {
        Brush.linearGradient(
            listOf(
                scheme.surfaceVariant.copy(alpha = 0.7f),
                scheme.surface.copy(alpha = 0.45f),
            ),
        )
    }
    val contentColor by animateColorAsState(
        targetValue = if (enabled) scheme.onPrimary else scheme.onSurface.copy(alpha = 0.5f),
        animationSpec = tween(180),
        label = "liquidButtonContentColor",
    )
    val disabledScrim by animateFloatAsState(
        targetValue = if (enabled) 0f else 0.42f,
        animationSpec = tween(180),
        label = "liquidButtonDisabledScrim",
    )
    val clickable = enabled && state != LiquidButtonState.Generating

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .pressScale(interaction)
            .clip(shape)
            .background(background, shape)
            .border(1.dp, glassBorder(), shape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = contentColor),
                enabled = clickable,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        // Keep the disabled state obvious without changing the liquid-glass palette.
        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.surface.copy(alpha = disabledScrim)),
        )
        // Top gloss
        Box(
            Modifier
                .fillMaxWidth()
                .height(26.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                    ),
                ),
        )
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(initialScale = 0.9f)) togetherWith
                    (fadeOut(tween(140)) + scaleOut(targetScale = 0.95f)) using
                    SizeTransform(clip = false)
            },
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            label = "liquidButtonContent",
        ) { target ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (target) {
                    LiquidButtonState.Idle -> {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = contentColor,
                        )
                        Spacer(Modifier.size(9.dp))
                        Text(
                            text = if (enabled) "音声を生成" else "テキストを入力してください",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                        )
                    }

                    LiquidButtonState.Generating -> {
                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                            ArcProgress(
                                progress = progress,
                                color = contentColor,
                                modifier = Modifier.size(30.dp),
                            )
                            DancingBars(
                                color = contentColor,
                                barCount = 3,
                                barWidth = 2.dp,
                                barHeight = 9.dp,
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Text(
                            text = "生成中… ${(progress * 100).toInt()}%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                        )
                    }

                    LiquidButtonState.Done -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = contentColor,
                        )
                        Spacer(Modifier.size(9.dp))
                        Text(
                            text = if (enabled) "生成完了 ・ もう一度" else "テキストを入力してください",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcProgress(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(280),
        label = "arcProgress",
    )
    Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = color.copy(alpha = 0.28f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 360f * animated,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}
