package dev.irodori.tts.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.ui.components.AnimatedBottomNav
import dev.irodori.tts.ui.components.AtmosphericBackground
import dev.irodori.tts.ui.components.MiniPlayer
import dev.irodori.tts.ui.components.NowPlayingScreen
import dev.irodori.tts.ui.screens.GenerateScreen
import dev.irodori.tts.ui.screens.HistoryScreen
import dev.irodori.tts.ui.screens.SettingsScreen
import dev.irodori.tts.vm.GenerationViewModel
import dev.irodori.tts.vm.PlayerViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val container = (context.applicationContext as IrodoriApp).container
    val snackbarHostState = remember { SnackbarHostState() }
    val playerVm: PlayerViewModel = viewModel()
    val generationVm: GenerationViewModel = viewModel()
    val hazeState = remember { HazeState() }

    // AppRoot only needs to know whether something is loaded. Position ticks are read by the
    // player surfaces themselves so the tab content is not recomposed every 200 ms.
    val hasPlayback by remember(playerVm) {
        playerVm.playback.map { it.item != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerVm.playback.value.item != null)

    LaunchedEffect(container) {
        container.messages.events.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var bottomUiVisible by remember { mutableStateOf(true) }
    var aboutOpen by remember { mutableStateOf(false) }
    var themeWriteOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val navigationBarBottom = with(density) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }

    LaunchedEffect(hasPlayback) {
        if (!hasPlayback) showNowPlaying = false
    }

    // Closing the keyboard should not leave the navigation hidden from an earlier scroll.
    LaunchedEffect(imeVisible) {
        if (!imeVisible) bottomUiVisible = true
    }

    val closeNowPlaying = {
        bottomUiVisible = true
        showNowPlaying = false
    }

    BackHandler(enabled = showNowPlaying) {
        closeNowPlaying()
    }

    // Top-level destinations: Back returns to the Generate tab instead of exiting.
    // Child screens register their own handlers for overlays, which take precedence.
    BackHandler(enabled = tab != 0 && !showNowPlaying && !aboutOpen && !themeWriteOpen) {
        tab = 0
    }

    // When the bottom tabs are hidden by scrolling, tapping the lower part of the
    // screen brings them back silently. The detector only observes
    // (never consumes), so buttons/scrolls underneath keep working; a real scroll
    // exceeds touch slop and is not mistaken for a tap.
    val tapToRevealTabs = Modifier.pointerInput(bottomUiVisible, showNowPlaying, imeVisible) {
        if (bottomUiVisible || showNowPlaying || imeVisible) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(PointerEventPass.Main)
                    .changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                val downPosition = down.position
                val downTime = down.uptimeMillis
                var upPosition: Offset? = null
                var upTime = 0L
                var released = false
                while (!released) {
                    val change = awaitPointerEvent(PointerEventPass.Main).changes.firstOrNull()
                    when {
                        change == null -> released = true
                        change.changedToUpIgnoreConsumed() -> {
                            upPosition = change.position
                            upTime = change.uptimeMillis
                            released = true
                        }
                        !change.pressed -> released = true
                    }
                }
                val up = upPosition ?: continue
                val quickTap = upTime - downTime <= 300L
                val stayedPut = (up - downPosition).getDistance() <= viewConfiguration.touchSlop
                if (quickTap && stayedPut && up.y > size.height * 0.70f) {
                    bottomUiVisible = true
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().then(tapToRevealTabs)) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                // While Now Playing is open, the tab UI is obscured and must not be
                // reachable through touch exploration or TalkBack either.
                .then(
                    if (showNowPlaying) {
                        Modifier.clearAndSetSemantics {}
                    } else {
                        Modifier
                    },
                ),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = !showNowPlaying && !imeVisible && !aboutOpen && !themeWriteOpen,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(140)),
                ) {
                    Column(Modifier.navigationBarsPadding()) {
                        AnimatedVisibility(
                            visible = hasPlayback,
                            enter = slideInVertically { it / 2 } + fadeIn(tween(220)),
                            exit = slideOutVertically { it / 2 } + fadeOut(tween(160)),
                        ) {
                            MiniPlayerHost(
                                playerVm = playerVm,
                                hazeState = hazeState,
                                onExpand = {
                                    bottomUiVisible = true
                                    showNowPlaying = true
                                },
                            )
                        }
                        AnimatedVisibility(
                            visible = bottomUiVisible,
                            enter = slideInVertically { it } + fadeIn(tween(180)),
                            exit = slideOutVertically { it } + fadeOut(tween(140)),
                        ) {
                            AnimatedBottomNav(
                                selected = tab,
                                onSelect = { selected ->
                                    if (selected == tab) {
                                        bottomUiVisible = true
                                    } else {
                                        tab = selected
                                        bottomUiVisible = true
                                    }
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                hazeState = hazeState,
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            // The bottom bar owns the navigation-bar inset while it is visible. If it is
            // temporarily hidden (for example during an IME transition), keep the same
            // safe area so the last list item never sits under the system navigation bar.
            val bottomInset = if (imeVisible) {
                0.dp
            } else {
                maxOf(innerPadding.calculateBottomPadding(), navigationBarBottom)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .hazeSource(hazeState),
            ) {
                AtmosphericBackground(Modifier.fillMaxSize())
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (
                            slideInHorizontally(tween(320)) { if (forward) it / 10 else -it / 10 } +
                                fadeIn(tween(260))
                            ) togetherWith (
                            slideOutHorizontally(tween(260)) { if (forward) -it / 10 else it / 10 } +
                                fadeOut(tween(160))
                            )
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "tabContent",
                ) { targetTab ->
                    when (targetTab) {
                        0 -> GenerateScreen(
                            onOpenSettings = { tab = 2 },
                            onThemeWriteOpenChange = { themeWriteOpen = it },
                            onBottomUiVisibilityChange = { bottomUiVisible = it },
                            bottomContentPadding = bottomInset,
                            imeVisible = imeVisible,
                            vm = generationVm,
                        )

                        1 -> HistoryScreen(
                            onGoToGenerate = { tab = 0 },
                            onRestoreEntry = { entry ->
                                if (generationVm.restoreFromHistory(entry)) {
                                    tab = 0
                                    bottomUiVisible = true
                                }
                            },
                            onBottomUiVisibilityChange = { bottomUiVisible = it },
                            bottomContentPadding = bottomInset,
                        )

                        else -> SettingsScreen(
                            bottomContentPadding = bottomInset,
                            onBottomUiVisibilityChange = { bottomUiVisible = it },
                            onAboutOpenChange = { aboutOpen = it },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showNowPlaying && hasPlayback,
            enter = slideInVertically(tween(420)) { it } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(340)) { it } + fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Full-screen scrim that swallows touches so the tab UI cannot be operated
                // through the Now Playing surface.
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false).consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                            }
                        },
                )
                NowPlayingHost(
                    playerVm = playerVm,
                    onClose = closeNowPlaying,
                )
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerHost(
    playerVm: PlayerViewModel,
    hazeState: HazeState,
    onExpand: () -> Unit,
) {
    val playback by playerVm.playback.collectAsStateWithLifecycle()
    MiniPlayer(
        state = playback,
        onToggle = playerVm::toggle,
        onExpand = onExpand,
        onNext = playerVm::next,
        onPrevious = playerVm::previous,
        onDismiss = playerVm::dismiss,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        hazeState = hazeState,
    )
}

@Composable
private fun NowPlayingHost(
    playerVm: PlayerViewModel,
    onClose: () -> Unit,
) {
    val playback by playerVm.playback.collectAsStateWithLifecycle()
    NowPlayingScreen(
        state = playback,
        onClose = onClose,
        onToggle = playerVm::toggle,
        onSeek = playerVm::seekTo,
        onNext = playerVm::next,
        onPrevious = playerVm::previous,
        onSave = playerVm::saveCurrent,
        onDelete = playerVm::deleteCurrent,
    )
}
