package com.harbor.tv.ui

import android.app.Activity
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.player.HarborPlayerController
import com.harbor.tv.player.ui.PersistentPlayerLayer
import com.harbor.tv.ui.components.AddToPlaylistDialog
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.screens.HomeScreen
import com.harbor.tv.ui.screens.MoviesScreen
import com.harbor.tv.ui.screens.PlaylistsScreen
import com.harbor.tv.ui.screens.SettingsScreen
import com.harbor.tv.ui.screens.SourcesScreen
import com.harbor.tv.ui.screens.TvShowsScreen
import com.harbor.tv.ui.theme.HarborColors
import com.harbor.tv.ui.theme.HarborTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class NavDest(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    MOVIES("Movies", Icons.Default.Movie),
    TV_SHOWS("TV Shows", Icons.Default.Tv),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay),
    SOURCES("Files & Sources", Icons.Default.Folder),
    SETTINGS("Settings", Icons.Default.Settings),
}

private class RailEntryGuard {
    var explicit: Boolean = false
}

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
        var exitHintNonce by remember { mutableIntStateOf(0) }
        var showExitHintPill by remember { mutableStateOf(false) }

        val railItemRequesters = remember { NavDest.entries.associateWith { FocusRequester() } }
        val pipRailFocusRequester = remember { FocusRequester() }
        val exitRailFocusRequester = remember { FocusRequester() }
        val railEntryGuard = remember { RailEntryGuard() }

        val contentFocusRequester = remember(currentDest) { FocusRequester() }
        val tabPrimaryFocusRequester = remember(currentDest) { FocusRequester() }

        val isPlayerFullscreen = activePlayback != null && playerMode == PlayerDisplayMode.FULLSCREEN

        val focusRailAtCurrent: () -> Unit = {
            scope.launch {
                railEntryGuard.explicit = true
                try {
                    (railItemRequesters[currentDest] ?: railItemRequesters.getValue(NavDest.HOME))
                        .requestFocusWithRetry()
                } finally {
                    railEntryGuard.explicit = false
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
            playerMode = PlayerDisplayMode.HIDDEN
            activePlayback = null
            focusContentTrigger++
        }
        val exitApp: () -> Unit = {
            activeController?.release()
            activeController = null
            playerMode = PlayerDisplayMode.HIDDEN
            activePlayback = null
            (context as? Activity)?.finish()
        }

        val visibleNavDests = remember(
            settings.showNavMovies,
            settings.showNavTvShows,
            settings.showNavPlaylists,
            settings.showNavSources,
        ) {
            buildList {
                add(NavDest.HOME)
                if (settings.showNavMovies) add(NavDest.MOVIES)
                if (settings.showNavTvShows) add(NavDest.TV_SHOWS)
                if (settings.showNavPlaylists) add(NavDest.PLAYLISTS)
                if (settings.showNavSources) add(NavDest.SOURCES)
                add(NavDest.SETTINGS)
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

        LaunchedEffect(visibleNavDests, currentDest) {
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

        LaunchedEffect(currentDest, focusContentTrigger, isPlayerFullscreen) {
            if (isPlayerFullscreen || playlistTargetItem != null) return@LaunchedEffect
            if (focusContentTrigger == 0 && contentHasFocus) return@LaunchedEffect
            withFrameNanos { }
            if (isPlayerFullscreen || playlistTargetItem != null || !rootView.hasWindowFocus()) return@LaunchedEffect
            contentFocusRequester.requestFocusWithRetry()
        }

        // Self-heal focus automatically only when our main window is active and neither rail nor content has focus
        LaunchedEffect(railFocused, contentHasFocus, isPlayerFullscreen, playlistTargetItem) {
            if (!isPlayerFullscreen && playlistTargetItem == null && !railFocused && !contentHasFocus) {
                delay(180L)
                if (!isPlayerFullscreen && playlistTargetItem == null && !railFocused && !contentHasFocus && rootView.hasWindowFocus()) {
                    contentFocusRequester.requestFocusWithRetry()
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
                ShortBackOutcome.GO_HOME -> {
                    currentDest = NavDest.HOME
                    focusContentTrigger++
                }
                ShortBackOutcome.SHOW_EXIT_HINT -> exitHintNonce++
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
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
                            scope.launch { contentFocusRequester.requestFocusWithRetry() }
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode == KeyEvent.KEYCODE_BACK) {
                        when (ev.type) {
                            KeyEventType.KeyDown -> {
                                if (native.repeatCount == 0) {
                                    backLongPressHandled = false
                                    backHoldJob?.cancel()
                                    backHoldJob = scope.launch {
                                        delay(500L)
                                        when (resolveRootHoldBack(currentDest, railFocused, playerMode)) {
                                            HoldBackOutcome.EXIT_APP -> {
                                                backLongPressHandled = true
                                                exitApp()
                                            }
                                            HoldBackOutcome.FOCUS_RAIL -> {
                                                backLongPressHandled = true
                                                focusRailAtCurrent()
                                            }
                                            HoldBackOutcome.NONE -> Unit
                                        }
                                    }
                                } else if (backLongPressHandled) {
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEventType.KeyUp -> {
                                backHoldJob?.cancel()
                                backHoldJob = null
                                if (backLongPressHandled) {
                                    backLongPressHandled = false
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                    }
                    false
                },
        ) {
            // MainAppContent stays intact underneath fullscreen/PiP player; focus blocked in fullscreen
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties {
                        canFocus = !isPlayerFullscreen
                        this.onEnter = {
                            if (isPlayerFullscreen) cancelFocusChange()
                        }
                    }
                    .focusGroup(),
            ) {
                // Fixed-width content area alongside the 60dp icon-only sidebar; keyed per tab for clean focusRestorer
                key(currentDest) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 60.dp, end = 20.dp)
                            .focusRequester(contentFocusRequester)
                            .focusRestorer(tabPrimaryFocusRequester)
                            .focusGroup()
                            .onFocusChanged { contentHasFocus = it.hasFocus },
                    ) {
                        when (currentDest) {
                            NavDest.HOME -> HomeScreen(
                                viewModel = viewModel,
                                onPlay = startPlayback,
                                onNavigateSources = {
                                    currentDest = NavDest.SOURCES
                                    focusContentTrigger++
                                },
                                onNavigateSettings = {
                                    currentDest = NavDest.SETTINGS
                                    focusContentTrigger++
                                },
                                onNavigateTvShows = {
                                    currentDest = NavDest.TV_SHOWS
                                    focusContentTrigger++
                                },
                                onAddToPlaylistRequest = { playlistTargetItem = it },
                                primaryFocusRequester = tabPrimaryFocusRequester,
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
                            .background(HarborColors.Surface)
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
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                Surface(
                                    onClick = {
                                        currentDest = dest
                                        focusContentTrigger++
                                    },
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = if (selected) HarborColors.SurfaceElevated else HarborColors.Surface,
                                        focusedContainerColor = HarborColors.SurfaceHighlight,
                                    ),
                                    border = ClickableSurfaceDefaults.border(
                                        focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                    modifier = Modifier
                                        .size(44.dp)
                                        .focusRequester(itemRequester)
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            right = contentFocusRequester
                                            up = upRequester
                                            down = downRequester
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = dest.label,
                                            tint = if (selected) HarborColors.Cyan else HarborColors.TextSecondary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (pipActive) {
                            val pipIdx = visibleNavDests.size
                            Surface(
                                onClick = expandFromPip,
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = HarborColors.SurfaceElevated,
                                    focusedContainerColor = HarborColors.SurfaceHighlight,
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                modifier = Modifier
                                    .size(44.dp)
                                    .focusRequester(pipRailFocusRequester)
                                    .focusProperties {
                                        left = FocusRequester.Cancel
                                        right = contentFocusRequester
                                        up = railOrder[pipIdx - 1]
                                        down = exitRailFocusRequester
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Icon(
                                        imageVector = Icons.Default.PictureInPictureAlt,
                                        contentDescription = "Now Playing",
                                        tint = HarborColors.Cyan,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        val exitUpRequester = railOrder[railOrder.lastIndex - 1]
                        Surface(
                            onClick = exitApp,
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = HarborColors.Surface,
                                focusedContainerColor = HarborColors.SurfaceHighlight,
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            modifier = Modifier
                                .size(44.dp)
                                .focusRequester(exitRailFocusRequester)
                                .focusProperties {
                                    left = FocusRequester.Cancel
                                    right = contentFocusRequester
                                    up = exitUpRequester
                                    down = FocusRequester.Cancel
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = "Exit Harbor",
                                    tint = HarborColors.TextSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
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

            AnimatedVisibility(
                visible = showExitHintPill && !isPlayerFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .zIndex(25f),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, HarborColors.Border, RoundedCornerShape(10.dp))
                        .background(HarborColors.SurfaceElevated)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "Hold Back to exit",
                        style = MaterialTheme.typography.bodyLarge,
                        color = HarborColors.TextPrimary,
                    )
                }
            }

            AnimatedVisibility(
                visible = statusBanner != null && !isPlayerFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showExitHintPill) 74.dp else 24.dp)
                    .zIndex(25f),
            ) {
                statusBanner?.let { msg ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.SurfaceHighlight)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextPrimary)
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
