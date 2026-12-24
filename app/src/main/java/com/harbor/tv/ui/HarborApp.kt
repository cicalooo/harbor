package com.harbor.tv.ui

import android.app.Activity
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.HarborApplication
import com.harbor.tv.cast.CastPlayer
import com.harbor.tv.cast.DlnaReceiver
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.player.HarborPlayerController
import com.harbor.tv.player.ui.PersistentPlayerLayer
import com.harbor.tv.ui.components.AddToPlaylistDialog
import com.harbor.tv.ui.components.AmbientBackdrop
import com.harbor.tv.ui.components.HintPill
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.components.riseIn
import com.harbor.tv.ui.screens.HomeScreen
import com.harbor.tv.ui.screens.MoviesScreen
import com.harbor.tv.ui.screens.PlaylistsScreen
import com.harbor.tv.ui.screens.SearchScreen
import com.harbor.tv.ui.screens.SettingsScreen
import com.harbor.tv.ui.screens.SourcesScreen
import com.harbor.tv.ui.screens.TvShowsScreen
import com.harbor.tv.ui.theme.HarborColors
import com.harbor.tv.ui.theme.HarborTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class NavDest(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    SEARCH("Search", Icons.Default.Search),
    MOVIES("Movies", Icons.Default.Movie),
    TV_SHOWS("TV Shows", Icons.Default.Tv),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay),
    SOURCES("Files & Sources", Icons.Default.Folder),
    SETTINGS("Settings", Icons.Default.Settings),
}

/** Lets focus into the rail or the page only when the user asked for it; pages also request focus as they load. */
private class FocusEntryGuard {
    var explicit: Boolean = false
}

/** The page follows the rail highlight after this pause, so running past a page does not build it. */
private const val RAIL_SETTLE_MS = 140L

private const val HOLD_BACK_HINT_MS = 200L
private const val HOLD_BACK_FILL_MS = 600

@OptIn(UnstableApi::class)
@Composable
fun HarborApp(viewModel: HarborViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsState()
    HarborTheme(themePreset = settings.themePreset) {
        val context = LocalContext.current
        val rootView = LocalView.current
        val scope = rememberCoroutineScope()
        var currentDest by remember { mutableStateOf(NavDest.HOME) }
        var activePlayback by remember { mutableStateOf<PlaybackRequest?>(null) }
        var playerMode by remember { mutableStateOf(PlayerDisplayMode.HIDDEN) }
        var activeController by remember { mutableStateOf<HarborPlayerController?>(null) }
        var railFocused by remember { mutableStateOf(false) }
        var contentHasFocus by remember { mutableStateOf(false) }
        var playlistTargetItem by remember { mutableStateOf<MediaItemWithDetails?>(null) }
        var focusContentTrigger by remember { mutableIntStateOf(0) }
        var backHoldJob by remember { mutableStateOf<Job?>(null) }
        var backLongPressHandled by remember { mutableStateOf(false) }
        val holdBackProgress = remember { Animatable(0f) }
        var holdBackTarget by remember { mutableStateOf(HoldBackOutcome.NONE) }
        var exitHintNonce by remember { mutableIntStateOf(0) }
        var showExitHintPill by remember { mutableStateOf(false) }
        var exiting by remember { mutableStateOf(false) }
        var railJob by remember { mutableStateOf<Job?>(null) }

        val railItemRequesters = remember { NavDest.entries.associateWith { FocusRequester() } }
        val pipRailFocusRequester = remember { FocusRequester() }
        val exitRailFocusRequester = remember { FocusRequester() }
        val railEntryGuard = remember { FocusEntryGuard() }
        val contentEntryGuard = remember { FocusEntryGuard() }

        val contentFocusRequester = remember(currentDest) { FocusRequester() }
        val tabPrimaryFocusRequester = remember(currentDest) { FocusRequester() }

        val isPlayerFullscreen = activePlayback != null && playerMode == PlayerDisplayMode.FULLSCREEN

        val visibleNavDests = remember(
            settings.showNavMovies,
            settings.showNavTvShows,
            settings.showNavPlaylists,
            settings.showNavSources,
        ) {
            buildList {
                add(NavDest.HOME)
                add(NavDest.SEARCH)
                if (settings.showNavMovies) add(NavDest.MOVIES)
                if (settings.showNavTvShows) add(NavDest.TV_SHOWS)
                if (settings.showNavPlaylists) add(NavDest.PLAYLISTS)
                if (settings.showNavSources) add(NavDest.SOURCES)
                add(NavDest.SETTINGS)
            }
        }

        val focusRailAtCurrent: () -> Unit = {
            scope.launch {
                railEntryGuard.explicit = true
                try {
                    // A show can be open while TV Shows is hidden from the menu
                    railItemRequesters.getValue(if (currentDest in visibleNavDests) currentDest else NavDest.HOME)
                        .requestFocusWithRetry()
                } finally {
                    railEntryGuard.explicit = false
                }
            }
        }

        val enterContent: suspend () -> Unit = {
            contentEntryGuard.explicit = true
            try {
                contentFocusRequester.requestFocusWithRetry()
            } finally {
                contentEntryGuard.explicit = false
            }
        }
        // Shows a page and moves the highlight into it
        val openPage: (NavDest) -> Unit = { dest ->
            railJob?.cancel()
            currentDest = dest
            focusContentTrigger++
        }
        // Search opens on OK only, with its bar highlighted
        val searchBarFocusRequester = remember { FocusRequester() }
        val openSearch: () -> Unit = {
            railJob?.cancel()
            if (currentDest != NavDest.SEARCH) viewModel.searchQuery.value = ""
            currentDest = NavDest.SEARCH
            scope.launch {
                withFrameNanos { }
                // Entering a page goes to whatever was last highlighted there, so the bar needs its own request
                enterContent()
                searchBarFocusRequester.requestFocusWithRetry()
            }
        }
        // Shows a page while the highlight stays on the rail
        val previewPage: (NavDest) -> Unit = { dest ->
            railJob?.cancel()
            if (dest != currentDest) {
                railJob = scope.launch {
                    delay(RAIL_SETTLE_MS)
                    currentDest = dest
                }
            }
        }

        val startPlayback: (PlaybackRequest) -> Unit = { req ->
            activePlayback = req
            playerMode = PlayerDisplayMode.FULLSCREEN
        }
        val minimizeToPip: () -> Unit = {
            if (activePlayback != null) {
                playerMode = PlayerDisplayMode.PIP
                focusContentTrigger++
            }
        }
        val expandFromPip: () -> Unit = {
            if (activePlayback != null) {
                playerMode = PlayerDisplayMode.FULLSCREEN
            }
        }
        val stopPlayback: () -> Unit = {
            // A title ending in the small player must not move focus while someone is browsing
            if (playerMode != PlayerDisplayMode.PIP) focusContentTrigger++
            playerMode = PlayerDisplayMode.HIDDEN
            activePlayback = null
        }
        val exitApp: () -> Unit = {
            activeController?.release()
            activeController = null
            playerMode = PlayerDisplayMode.HIDDEN
            activePlayback = null
            exiting = true
            scope.launch {
                delay(220L) // Let the fade finish
                (context as? Activity)?.finishAndRemoveTask()
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.runWhileVisible() }
        }

        val castReceiver = remember {
            DlnaReceiver(
                context.applicationContext as HarborApplication,
                object : CastPlayer {
                    override suspend fun state() = withContext(Dispatchers.Main) { activeController?.state?.value }
                    override suspend fun start(item: MediaItemWithDetails) = withContext(Dispatchers.Main) {
                        startPlayback(PlaybackRequest(listOf(item), startIndex = 0, resume = false))
                        // Until the player is up, the phone would hear that nothing is playing
                        withTimeoutOrNull(3_000L) { while (activeController == null) delay(50L) }
                        Unit
                    }
                    override suspend fun play() = withContext(Dispatchers.Main) { activeController?.player?.play() ?: Unit }
                    override suspend fun pause() = withContext(Dispatchers.Main) { activeController?.player?.pause() ?: Unit }
                    override suspend fun stop() = withContext(Dispatchers.Main) { if (activePlayback != null) stopPlayback() }
                    override suspend fun seek(positionMs: Long) =
                        withContext(Dispatchers.Main) { activeController?.seekTo(positionMs) ?: Unit }
                },
            )
        }
        LaunchedEffect(lifecycleOwner, settings.dlnaReceiverEnabled) {
            if (settings.dlnaReceiverEnabled) {
                lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { castReceiver.run() }
            }
        }

        val pipActive = activePlayback != null && playerMode == PlayerDisplayMode.PIP
        val railOrder = remember(visibleNavDests, pipActive) {
            buildList {
                visibleNavDests.forEach { add(railItemRequesters.getValue(it)) }
                if (pipActive) add(pipRailFocusRequester)
                add(exitRailFocusRequester)
            }
        }

        // Only when the menu changes, so a series card still opens its show while TV Shows is hidden
        LaunchedEffect(visibleNavDests) {
            if (currentDest !in visibleNavDests) {
                currentDest = NavDest.HOME
            }
        }

        LaunchedEffect(exitHintNonce) {
            if (exitHintNonce > 0) {
                showExitHintPill = true
                delay(2_500L)
                showExitHintPill = false
            }
        }

        LaunchedEffect(focusContentTrigger, isPlayerFullscreen) {
            if (isPlayerFullscreen || playlistTargetItem != null) return@LaunchedEffect
            if (focusContentTrigger == 0 && contentHasFocus) return@LaunchedEffect
            withFrameNanos { }
            if (isPlayerFullscreen || playlistTargetItem != null || !rootView.hasWindowFocus()) return@LaunchedEffect
            enterContent()
        }

        // Self-heal focus automatically only when our main window is active and neither rail nor content has focus
        LaunchedEffect(railFocused, contentHasFocus, isPlayerFullscreen, playlistTargetItem) {
            if (!isPlayerFullscreen && playlistTargetItem == null && !railFocused && !contentHasFocus) {
                delay(180L)
                if (!isPlayerFullscreen && playlistTargetItem == null && !railFocused && !contentHasFocus && rootView.hasWindowFocus()) {
                    enterContent()
                }
            }
        }

        val playlists by viewModel.playlists.collectAsState()
        val statusBanner by viewModel.statusBanner.collectAsState()

        LaunchedEffect(statusBanner) {
            if (statusBanner != null) {
                delay(4000)
                viewModel.clearStatusBanner()
            }
        }

        BackHandler(enabled = playlistTargetItem == null && !isPlayerFullscreen) {
            when (resolveRootShortBack(currentDest, railFocused, playerMode)) {
                ShortBackOutcome.EXPAND_PIP -> expandFromPip()
                ShortBackOutcome.FOCUS_RAIL -> focusRailAtCurrent()
                ShortBackOutcome.GO_HOME -> openPage(NavDest.HOME)
                ShortBackOutcome.SHOW_EXIT_HINT -> exitHintNonce++
            }
        }

        val appAlpha by animateFloatAsState(if (exiting) 0f else 1f, tween(200), label = "exit")
        // A dialog takes window focus, so everything behind any dialog softens
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        val dialogBlur = animateFloatAsState(
            targetValue = if (settings.ambientEffectsEnabled && !windowFocused && !isPlayerFullscreen) 14f else 0f,
            animationSpec = tween(260),
            label = "dialogBlur",
        )
        val ambientArtwork by viewModel.ambientArtwork.collectAsState()
        val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                // Only while leaving, so the video surface never sits inside a layer
                .then(if (exiting) Modifier.graphicsLayer { alpha = appAlpha } else Modifier)
                .background(HarborColors.Bg)
                .onPreviewKeyEvent { ev ->
                    if (!rootView.hasWindowFocus() || playlistTargetItem != null || isPlayerFullscreen) {
                        return@onPreviewKeyEvent false
                    }
                    val native = ev.nativeKeyEvent
                    if (ev.type == KeyEventType.KeyDown && pipActive && activeController != null) {
                        when (native.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                activeController?.togglePlayPause()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                activeController?.player?.play()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                activeController?.player?.pause()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_MEDIA_STOP -> {
                                stopPlayback()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                activeController?.playNext()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                activeController?.playPrevious()
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    if (ev.type == KeyEventType.KeyDown &&
                        !railFocused && !contentHasFocus &&
                        (native.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                            native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                            native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                            native.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                            native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                            native.keyCode == KeyEvent.KEYCODE_ENTER)
                    ) {
                        if (native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                            focusRailAtCurrent()
                        } else {
                            scope.launch { enterContent() }
                        }
                        return@onPreviewKeyEvent true
                    }
                    // Back never goes further down: Compose reads it as "leave this focus group" and would swallow it
                    if (native.keyCode == KeyEvent.KEYCODE_BACK) {
                        when (ev.type) {
                            KeyEventType.KeyDown -> {
                                if (native.repeatCount == 0) {
                                    backLongPressHandled = false
                                    backHoldJob?.cancel()
                                    backHoldJob = scope.launch {
                                        val outcome = resolveRootHoldBack(currentDest, playerMode)
                                        if (outcome == HoldBackOutcome.NONE) return@launch
                                        delay(HOLD_BACK_HINT_MS)
                                        holdBackProgress.snapTo(0f)
                                        holdBackTarget = outcome
                                        try {
                                            holdBackProgress.animateTo(1f, tween(HOLD_BACK_FILL_MS, easing = LinearEasing))
                                            backLongPressHandled = true
                                            if (outcome == HoldBackOutcome.EXIT_APP) exitApp() else openPage(NavDest.HOME)
                                        } finally {
                                            holdBackTarget = HoldBackOutcome.NONE
                                        }
                                    }
                                }
                            }
                            KeyEventType.KeyUp -> {
                                // Without a job the press began elsewhere, such as in a dialog that just closed
                                val isShortPress = backHoldJob != null && !backLongPressHandled && !native.isCanceled
                                backHoldJob?.cancel()
                                backHoldJob = null
                                backLongPressHandled = false
                                if (isShortPress) backDispatcher?.onBackPressed()
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                    false
                },
        ) {
            if (settings.ambientEffectsEnabled && !isPlayerFullscreen) {
                AmbientBackdrop(url = ambientArtwork, modifier = Modifier.fillMaxSize())
            }

            // MainAppContent stays intact underneath fullscreen/PiP player; focus blocked in fullscreen
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val radius = dialogBlur.value.dp.toPx()
                        renderEffect = if (radius > 0.5f) BlurEffect(radius, radius) else null
                    }
                    .focusProperties {
                        canFocus = !isPlayerFullscreen
                        this.onEnter = {
                            if (isPlayerFullscreen) cancelFocusChange()
                        }
                    }
                    .focusGroup(),
            ) {
                // The guard needs its own group: focusRestorer below already uses onEnter
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 80.dp, end = 28.dp)
                        .focusProperties {
                            onEnter = { if (railFocused && !contentEntryGuard.explicit) cancelFocusChange() }
                        }
                        .focusGroup(),
                ) {
                // Keyed per tab for clean focusRestorer
                key(currentDest) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .riseIn()
                            .focusRequester(contentFocusRequester)
                            .focusRestorer(tabPrimaryFocusRequester)
                            .focusGroup()
                            .onFocusChanged { contentHasFocus = it.hasFocus },
                    ) {
                        when (currentDest) {
                            NavDest.HOME -> HomeScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onNavigateSources = { openPage(NavDest.SOURCES) },
                                onNavigateSettings = { openPage(NavDest.SETTINGS) },
                                onNavigateTvShows = { openPage(NavDest.TV_SHOWS) },
                                isOnScreen = !isPlayerFullscreen,
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                            )

                            NavDest.SEARCH -> SearchScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onNavigateTvShows = { openPage(NavDest.TV_SHOWS) },
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                                barFocusRequester = searchBarFocusRequester,
                            )

                            NavDest.MOVIES -> MoviesScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                            )

                            NavDest.TV_SHOWS -> TvShowsScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                                onBackToSearch = { openPage(NavDest.SEARCH) },
                            )

                            NavDest.PLAYLISTS -> PlaylistsScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                            )

                            NavDest.SOURCES -> SourcesScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
                            )

                            NavDest.SETTINGS -> SettingsScreen(
                                viewModel = viewModel,
                                primaryFocusRequester = tabPrimaryFocusRequester,
                                onBeforeDbRestore = stopPlayback,
                            )
                        }
                    }
                }
                }

                // Fixed 60dp icon-only left navigation rail: redirects entry to currentDest and clamps edges
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(61.dp)
                        .fillMaxHeight()
                        .zIndex(10f),
                ) {
                    Column(
                        modifier = Modifier
                            .width(60.dp)
                            .fillMaxHeight()
                            .background(HarborColors.Surface.copy(alpha = if (settings.ambientEffectsEnabled) 0.55f else 1f))
                            .focusProperties {
                                this.onEnter = {
                                    if (!railFocused && !railEntryGuard.explicit) {
                                        cancelFocusChange()
                                        if (requestedFocusDirection == FocusDirection.Left) {
                                            focusRailAtCurrent()
                                        }
                                    }
                                }
                            }
                            .focusGroup()
                            .onFocusChanged { railFocused = it.hasFocus }
                            .padding(vertical = 18.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        // Every page plus Now Playing and Exit has to fit in 540dp
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        HarborDiamondMark(
                            modifier = Modifier
                                .padding(vertical = 8.dp)
                                .size(24.dp),
                        )

                        Spacer(Modifier.height(4.dp))

                        visibleNavDests.forEachIndexed { idx, dest ->
                            val selected = dest == currentDest
                            val itemRequester = railItemRequesters.getValue(dest)
                            val upRequester = if (idx == 0) FocusRequester.Cancel else railOrder[idx - 1]
                            val downRequester = railOrder[idx + 1]
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .width(3.dp)
                                            .height(20.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(HarborColors.Cyan),
                                    )
                                }
                                RailButton(
                                    icon = dest.icon,
                                    label = dest.label,
                                    tint = if (selected) HarborColors.Cyan else HarborColors.TextSecondary,
                                    raised = selected,
                                    onClick = { if (dest == NavDest.SEARCH) openSearch() else openPage(dest) },
                                    onEnterPage = { openPage(if (dest == NavDest.SEARCH) currentDest else dest) },
                                    onFocused = { if (dest == NavDest.SEARCH) railJob?.cancel() else previewPage(dest) },
                                    modifier = Modifier
                                        .focusRequester(itemRequester)
                                        .focusProperties {
                                            up = upRequester
                                            down = downRequester
                                        },
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (pipActive) {
                            val pipIdx = visibleNavDests.size
                            RailButton(
                                icon = Icons.Default.PictureInPictureAlt,
                                label = "Now Playing",
                                tint = HarborColors.Cyan,
                                raised = true,
                                onClick = expandFromPip,
                                onEnterPage = { openPage(currentDest) },
                                modifier = Modifier
                                    .focusRequester(pipRailFocusRequester)
                                    .focusProperties {
                                        up = railOrder[pipIdx - 1]
                                        down = exitRailFocusRequester
                                    },
                            )
                        }

                        val exitUpRequester = railOrder[railOrder.lastIndex - 1]
                        RailButton(
                            icon = Icons.AutoMirrored.Filled.ExitToApp,
                            label = "Exit Harbor",
                            tint = HarborColors.TextSecondary,
                            raised = false,
                            onClick = exitApp,
                            onEnterPage = { openPage(currentDest) },
                            modifier = Modifier
                                .focusRequester(exitRailFocusRequester)
                                .focusProperties {
                                    up = exitUpRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(HarborColors.Border),
                    )
                }
            }

            // Root-level Persistent Player Layer (single PlayerSurface kept mounted across Fullscreen <-> PiP)
            val playback = activePlayback
            if (playback != null && playerMode != PlayerDisplayMode.HIDDEN) {
                val isPip = playerMode == PlayerDisplayMode.PIP
                PersistentPlayerLayer(
                    request = playback,
                    isPip = isPip,
                    onMinimizeToPip = minimizeToPip,
                    onStopPlayback = stopPlayback,
                    onControllerBound = { activeController = it },
                    modifier = if (isPip) {
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(24.dp)
                            .size(320.dp, 180.dp)
                            .zIndex(20f)
                    } else {
                        Modifier
                            .fillMaxSize()
                            .zIndex(20f)
                    },
                )
            }

            val holding = holdBackTarget != HoldBackOutcome.NONE
            // Kept while the pill fades out
            var holdText by remember { mutableStateOf("") }
            if (holding) holdText = if (holdBackTarget == HoldBackOutcome.EXIT_APP) "Keep holding to exit" else "Keep holding to go Home"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .zIndex(25f),
            ) {
                AnimatedVisibility(
                    visible = statusBanner != null && !isPlayerFullscreen,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                ) {
                    // Kept while the pill fades out
                    var text by remember { mutableStateOf("") }
                    statusBanner?.let { text = it }
                    HintPill(text)
                }
                AnimatedVisibility(
                    visible = (holding || showExitHintPill) && !isPlayerFullscreen,
                    enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.92f),
                    exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.96f),
                ) {
                    if (holding || !showExitHintPill) {
                        HintPill(holdText, progress = { holdBackProgress.value })
                    } else {
                        HintPill("Hold Back to exit")
                    }
                }
            }
        }

        playlistTargetItem?.let { item ->
            AddToPlaylistDialog(
                item = item,
                playlists = playlists,
                onAddToPlaylist = { pid -> viewModel.addItemToPlaylist(pid, item.item) },
                onCreateAndAdd = { name -> viewModel.createPlaylist(name, initialItem = item.item) },
                onDismiss = { playlistTargetItem = null },
            )
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    raised: Boolean,
    onClick: () -> Unit,
    onEnterPage: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
) {
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (raised) HarborColors.SurfaceElevated.copy(alpha = 0.8f) else Color.Transparent,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        modifier = modifier
            .size(44.dp)
            .focusProperties { left = FocusRequester.Cancel }
            .onPreviewKeyEvent { ev ->
                val isRight = ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                if (isRight && ev.type == KeyEventType.KeyDown) onEnterPage()
                isRight
            }
            .onFocusChanged { if (it.isFocused) onFocused() },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun HarborDiamondMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.drawWithCache {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = size.minDimension * 0.44f
            val outerPath = Path().apply {
                moveTo(cx, cy - outerR)
                lineTo(cx + outerR, cy)
                lineTo(cx, cy + outerR)
                lineTo(cx - outerR, cy)
                close()
            }
            val innerR = size.minDimension * 0.17f
            val innerPath = Path().apply {
                moveTo(cx, cy - innerR)
                lineTo(cx + innerR, cy)
                lineTo(cx, cy + innerR)
                lineTo(cx - innerR, cy)
                close()
            }
            val outerStroke = Stroke(width = size.minDimension * 0.16f)
            onDrawBehind {
                drawPath(outerPath, color = HarborColors.LogoCyan, style = outerStroke)
                drawPath(innerPath, color = HarborColors.LogoCyan)
            }
        },
    )
}
