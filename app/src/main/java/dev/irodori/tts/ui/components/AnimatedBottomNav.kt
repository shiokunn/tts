package dev.irodori.tts.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import dev.irodori.tts.ui.theme.DesignTokens
import dev.irodori.tts.ui.theme.LocalIsDarkTheme

private data class NavDestination(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun AnimatedBottomNav(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val destinations = remember {
        listOf(
            NavDestination("生成", Icons.Outlined.AutoAwesome, Icons.Rounded.AutoAwesome),
            NavDestination("履歴", Icons.Outlined.History, Icons.Rounded.History),
            NavDestination("設定", Icons.Outlined.Tune, Icons.Rounded.Tune),
        )
    }
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    val hazeStyle = HazeMaterials.ultraThin(scheme.surface)
    val hazeModifier = if (hazeState != null) {
        Modifier.hazeEffect(hazeState, hazeStyle) {
            blurRadius = 24.dp
            noiseFactor = 0.06f
        }
    } else {
        Modifier
    }
    val shape = RoundedCornerShape(DesignTokens.DockCorner)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(DesignTokens.DockHeight)
            .clip(shape)
            .then(hazeModifier)
            .background(glassFill(strong = true), shape)
            .border(1.dp, glassBorder(), shape),
    ) {
        val itemWidth = maxWidth / destinations.size
        val blobOffset by animateDpAsState(
            targetValue = itemWidth * selected,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "navBlobOffset",
        )

        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = blobOffset + 5.dp)
                .width(itemWidth - 10.dp)
                .height(50.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            scheme.primary.copy(alpha = if (dark) 0.3f else 0.22f),
                            scheme.tertiary.copy(alpha = if (dark) 0.16f else 0.14f),
                        ),
                    ),
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.35f),
                            scheme.primary.copy(alpha = 0.12f),
                        ),
                    ),
                    RoundedCornerShape(21.dp),
                ),
        )

        Row(Modifier.fillMaxSize()) {
            destinations.forEachIndexed { index, destination ->
                val isSelected = selected == index
                val interaction = remember(destination) { MutableInteractionSource() }
                val iconScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.12f else 1f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                    label = "navIconScale$index",
                )
                val color by animateColorAsState(
                    targetValue = if (isSelected) {
                        scheme.onSurface
                    } else {
                        scheme.onSurfaceVariant.copy(alpha = 0.72f)
                    },
                    animationSpec = tween(DesignTokens.QuickTween),
                    label = "navColor$index",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(21.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = ripple(bounded = true, color = scheme.primary),
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (isSelected) {
                            destination.selectedIcon
                        } else {
                            destination.icon
                        },
                        contentDescription = destination.label,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                        tint = color,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = destination.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = color,
                    )
                }
            }
        }
    }
}
