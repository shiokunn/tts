package dev.irodori.tts.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.irodori.tts.ui.theme.DesignTokens
import dev.irodori.tts.ui.theme.LocalIsDarkTheme

/** Scales a surface slightly while pressed. Reads the state inside the draw layer. */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun glassFill(strong: Boolean = false): Brush {
    val dark = LocalIsDarkTheme.current
    val surface = MaterialTheme.colorScheme.surface
    val top = Color.White.copy(alpha = if (dark) (if (strong) 0.16f else 0.10f) else 0.58f)
    val body = surface.copy(
        alpha = if (dark) {
            if (strong) 0.72f else 0.55f
        } else {
            if (strong) 0.9f else 0.8f
        },
    )
    return Brush.verticalGradient(
        0f to top,
        0.16f to body,
        1f to body.copy(alpha = body.alpha * 0.94f),
    )
}

@Composable
fun glassBorder(): Brush {
    val dark = LocalIsDarkTheme.current
    return Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.3f else 0.75f),
            Color.White.copy(alpha = if (dark) 0.06f else 0.2f),
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
    )
}

/** Translucent glass container used for every grouped section. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(DesignTokens.CardCorner),
    strong: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    Column(
        modifier = modifier
            .shadow(
                elevation = if (dark) 12.dp else 6.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.28f),
            )
            .clip(shape)
            .background(glassFill(strong), shape)
            .border(BorderStroke(1.dp, glassBorder()), shape)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge.copy(
            letterSpacing = 0.08.sp,
            fontWeight = FontWeight.Medium,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            androidx.compose.material3.Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                androidx.compose.material3.Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun GlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(DesignTokens.ButtonCorner)
    val background = if (accent) {
        Brush.linearGradient(
            listOf(
                scheme.primary,
                scheme.primary.copy(alpha = 0.82f),
                scheme.tertiary.copy(alpha = 0.75f),
            ),
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (LocalIsDarkTheme.current) 0.16f else 0.7f),
                scheme.surface.copy(alpha = if (LocalIsDarkTheme.current) 0.24f else 0.5f),
            ),
        )
    }
    val contentColor = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        accent -> scheme.onPrimary
        else -> scheme.onSurface
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .pressScale(interaction)
            .clip(shape)
            .background(background, shape)
            .border(BorderStroke(1.dp, glassBorder()), shape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = contentColor),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor,
            )
            Spacer(Modifier.size(8.dp))
        }
        androidx.compose.material3.Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color? = null,
    size: androidx.compose.ui.unit.Dp = 48.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val shape = CircleShape
    val contentColor = tint ?: if (active) scheme.primary else scheme.onSurface
    Box(
        modifier = modifier
            .size(size)
            .pressScale(interaction)
            .clip(shape)
            .background(
                if (active) {
                    Brush.linearGradient(
                        listOf(
                            scheme.primary.copy(alpha = 0.26f),
                            scheme.tertiary.copy(alpha = 0.18f),
                        ),
                    )
                } else {
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = if (LocalIsDarkTheme.current) 0.12f else 0.6f),
                            scheme.surface.copy(alpha = 0.2f),
                        ),
                    )
                },
                shape,
            )
            .border(BorderStroke(1.dp, glassBorder()), shape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, color = contentColor),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(21.dp),
            tint = contentColor,
        )
    }
}

@Composable
fun GlassFab(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(58.dp)
            .pressScale(interaction, 0.92f)
            .shadow(
                elevation = 16.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = scheme.primary.copy(alpha = 0.35f),
                spotColor = scheme.primary.copy(alpha = 0.5f),
            )
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primary,
                        scheme.tertiary.copy(alpha = 0.85f),
                    ),
                ),
                CircleShape,
            )
            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = scheme.onPrimary),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(26.dp),
            tint = scheme.onPrimary,
        )
    }
}

@Composable
fun GlassPill(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (accent) {
                    Brush.horizontalGradient(
                        listOf(scheme.primary.copy(alpha = 0.26f), scheme.tertiary.copy(alpha = 0.2f)),
                    )
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            Color.White.copy(alpha = if (LocalIsDarkTheme.current) 0.1f else 0.55f),
                            scheme.surface.copy(alpha = 0.18f),
                        ),
                    )
                },
            )
            .border(1.dp, glassBorder(), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        leading?.invoke()
        androidx.compose.material3.Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) scheme.onSurface else scheme.onSurfaceVariant,
        )
    }
}



/**
 * Glass-styled single-choice dropdown field. [value] is the currently selected label;
 * [disabledOptions] indices render greyed out (used for unavailable engines, which stay
 * visible as the current selection instead of being silently rewritten).
 */
@Composable
fun GlassDropdown(
    value: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    disabledOptions: Set<Int> = emptySet(),
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clip(shape)
                .background(glassFill(), shape)
                .border(BorderStroke(1.dp, glassBorder()), shape)
                .clickable(role = Role.Button, onClickLabel = "選択肢を開く") { expanded = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                    enabled = index !in disabledOptions,
                    leadingIcon = if (index == selectedIndex) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
