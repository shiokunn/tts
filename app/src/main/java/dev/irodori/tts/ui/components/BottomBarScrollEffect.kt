package dev.irodori.tts.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Hides the bottom navigation after a real downward scroll and reveals it after an upward
 * scroll. A distance threshold plus a direction reset gives the bar hysteresis, so tiny
 * wobbles or a fling settling do not make it flicker.
 *
 * When [revealAtEnd] is true, reaching the end of the list also reveals the bar. This is
 * used by the generate screen so its fixed action bar is available at the end of the form.
 *
 * This only moves the navigation bar. The mini player remains available while scrolling.
 * Non-scrollable screens simply never call this effect.
 */
@Composable
fun BottomBarScrollEffect(
    listState: LazyListState,
    onVisibilityChange: (Boolean) -> Unit,
    threshold: androidx.compose.ui.unit.Dp = 24.dp,
    revealAtEnd: Boolean = false,
) {
    val thresholdPx = with(LocalDensity.current) { threshold.toPx() }
    var visible by remember { mutableStateOf(true) }
    var accumulated by remember { mutableFloatStateOf(0f) }
    var lastOffset by remember { mutableFloatStateOf(Float.NaN) }

    LaunchedEffect(listState, thresholdPx) {
        snapshotFlow {
            ScrollSnapshot(
                scrolling = listState.isScrollInProgress,
                index = listState.firstVisibleItemIndex,
                offset = listState.firstVisibleItemScrollOffset,
                canScrollForward = listState.canScrollForward,
            )
        }.collect { snapshot ->
            val scrolling = snapshot.scrolling
            val index = snapshot.index
            val offset = snapshot.offset
            // Item heights are far below 100k px; the index term keeps the sign correct
            // when the first visible item changes during a fling.
            val absolute = index * 100_000f + offset
            if (lastOffset.isNaN()) {
                lastOffset = absolute
                return@collect
            }
            if (revealAtEnd && !snapshot.canScrollForward) {
                accumulated = 0f
                lastOffset = absolute
                if (!visible) {
                    visible = true
                    onVisibilityChange(true)
                }
                return@collect
            }
            if (!scrolling) {
                accumulated = 0f
                lastOffset = absolute
                return@collect
            }
            val delta = absolute - lastOffset
            lastOffset = absolute
            if (delta == 0f) return@collect

            accumulated = (accumulated + delta).coerceIn(-thresholdPx * 2f, thresholdPx * 2f)
            if (delta > 0f && accumulated >= thresholdPx && visible) {
                visible = false
                accumulated = 0f
                onVisibilityChange(false)
            } else if (delta < 0f && accumulated <= -thresholdPx && !visible) {
                visible = true
                accumulated = 0f
                onVisibilityChange(true)
            }
        }
    }
}

private data class ScrollSnapshot(
    val scrolling: Boolean,
    val index: Int,
    val offset: Int,
    val canScrollForward: Boolean,
)
