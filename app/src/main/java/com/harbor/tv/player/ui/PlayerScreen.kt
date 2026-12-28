package com.harbor.tv.player.ui

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.key
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.HarborApplication
import com.harbor.tv.R
import com.harbor.tv.data.settings.AppSettings
import com.harbor.tv.data.settings.AudioOption
import com.harbor.tv.data.settings.SOUND_LEVEL_OPTIONS
import com.harbor.tv.data.settings.SOUND_RANGE_OPTION
import com.harbor.tv.data.settings.SPEAKER_LAYOUT_OPTION
import com.harbor.tv.data.settings.SubtitleColorPreset
import com.harbor.tv.data.settings.SubtitleEdgePreset
import com.harbor.tv.data.settings.SubtitleFontPreset
import com.harbor.tv.player.AdditiveSeekController
import com.harbor.tv.player.AspectZoomMode
import com.harbor.tv.player.ChapterMark
import com.harbor.tv.player.CodecStatsResolver
import com.harbor.tv.player.HarborPlayerController
import com.harbor.tv.player.PlayerUiState
import com.harbor.tv.player.VideoAspectCalculator
import com.harbor.tv.player.at
import com.harbor.tv.player.introEnd
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.formatDuration
import com.harbor.tv.ui.components.guardDialogSelectKeyUp
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class OsdDrawer {
    NONE,
    AUDIO,
    SUBTITLES,
    VIDEO,
    CHAPTERS,
    QUEUE,
}

private enum class OsdFocusTarget {
    PLAY,
    STOP,
    PREVIOUS,
    NEXT,
    AUDIO,
    SUBTITLES,
    VIDEO,
    CHAPTERS,
    QUEUE,
    STATS,
}

@OptIn(UnstableApi::class)
@Composable
fun PersistentPlayerLayer(
    request: PlaybackRequest,
    isPip: Boolean,
    onMinimizeToPip: () -> Unit,
    onStopPlayback: () -> Unit,
    onControllerBound: (HarborPlayerController?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HarborApplication
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val controller = remember {
        HarborPlayerController(
            app = app,
            scope = scope,
            activityProvider = { context as? Activity },
            rootViewProvider = { view },
        )
    }

    val settings by app.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val state by controller.state.collectAsState()

    var osdVisible by remember { mutableStateOf(true) }
    var activeDrawer by remember { mutableStateOf(OsdDrawer.NONE) }
    var previousDrawer by remember { mutableStateOf(OsdDrawer.NONE) }
    var wasOsdVisible by remember { mutableStateOf(false) }
    var lastOsdTarget by remember { mutableStateOf(OsdFocusTarget.PLAY) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var centerDownTimeMs by remember { mutableLongStateOf(0L) }

    val rootFocusRequester = remember { FocusRequester() }
    val osdPlayFocusRequester = remember { FocusRequester() }
    val osdStopFocusRequester = remember { FocusRequester() }
    val osdPreviousFocusRequester = remember { FocusRequester() }
    val osdNextFocusRequester = remember { FocusRequester() }
    val osdAudioFocusRequester = remember { FocusRequester() }
    val osdSubtitleFocusRequester = remember { FocusRequester() }
    val osdVideoFocusRequester = remember { FocusRequester() }
    val osdChaptersFocusRequester = remember { FocusRequester() }
    val osdQueueFocusRequester = remember { FocusRequester() }
    val osdStatsFocusRequester = remember { FocusRequester() }
    val osdScrubBarFocusRequester = remember { FocusRequester() }
    val drawerFocusRequester = remember { FocusRequester() }
    val errorBackFocusRequester = remember { FocusRequester() }
    val wakingCancelFocusRequester = remember { FocusRequester() }
    val nextUpPlayFocusRequester = remember { FocusRequester() }

    val modalOverlayActive = state.error != null || state.wakingStatus != null

    LaunchedEffect(request) {
        controller.startQueue(request.queue, request.startIndex, request.resume, request.isPlaylist)
    }

    LaunchedEffect(state.finished) {
        if (state.finished) onStopPlayback()
    }

    LaunchedEffect(isPip) {
        if (isPip) {
            activeDrawer = OsdDrawer.NONE
            osdVisible = false
        } else {
            activeDrawer = OsdDrawer.NONE
            osdVisible = true
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(osdVisible, activeDrawer, lastInteractionMs, state.isPlaying, isPip) {
        if (!isPip && osdVisible && activeDrawer == OsdDrawer.NONE && state.isPlaying) {
            delay(5_000L)
            if (System.currentTimeMillis() - lastInteractionMs >= 4_700L) {
                osdVisible = false
            }
        }
    }

    val resolveTargetRequester: (OsdFocusTarget) -> FocusRequester = { target ->
        when (target) {
            OsdFocusTarget.PLAY -> osdPlayFocusRequester
            OsdFocusTarget.STOP -> osdStopFocusRequester
            OsdFocusTarget.PREVIOUS -> osdPreviousFocusRequester
            OsdFocusTarget.NEXT -> osdNextFocusRequester
            OsdFocusTarget.AUDIO -> osdAudioFocusRequester
            OsdFocusTarget.SUBTITLES -> osdSubtitleFocusRequester
            OsdFocusTarget.VIDEO -> osdVideoFocusRequester
            OsdFocusTarget.CHAPTERS -> if (state.chapters.size > 1) osdChaptersFocusRequester else osdPlayFocusRequester
            OsdFocusTarget.QUEUE -> if (state.queue.size > 1) osdQueueFocusRequester else osdPlayFocusRequester
            OsdFocusTarget.STATS -> osdStatsFocusRequester
        }
    }

    LaunchedEffect(activeDrawer, osdVisible, isPip, state.error, state.wakingStatus != null, state.nextUpCountdownSec != null) {
        if (isPip) return@LaunchedEffect
        val closingDrawer = previousDrawer
        val openedFromHidden = !wasOsdVisible && osdVisible
        previousDrawer = activeDrawer
        wasOsdVisible = osdVisible

        when {
            state.wakingStatus != null -> wakingCancelFocusRequester.requestFocusWithRetry(attempts = 8)
            state.error != null -> errorBackFocusRequester.requestFocusWithRetry(attempts = 8)
            activeDrawer != OsdDrawer.NONE -> drawerFocusRequester.requestFocusWithRetry(attempts = 8)
            osdVisible -> {
                val targetRequester = when {
                    closingDrawer == OsdDrawer.AUDIO -> osdAudioFocusRequester
                    closingDrawer == OsdDrawer.SUBTITLES -> osdSubtitleFocusRequester
                    closingDrawer == OsdDrawer.VIDEO -> osdVideoFocusRequester
                    closingDrawer == OsdDrawer.CHAPTERS -> resolveTargetRequester(OsdFocusTarget.CHAPTERS)
                    closingDrawer == OsdDrawer.QUEUE -> if (state.queue.size > 1) osdQueueFocusRequester else osdPlayFocusRequester
                    openedFromHidden -> osdPlayFocusRequester
                    else -> resolveTargetRequester(lastOsdTarget)
                }
                targetRequester.requestFocusWithRetry(attempts = 8)
            }
            state.nextUpCountdownSec != null -> nextUpPlayFocusRequester.requestFocusWithRetry(attempts = 8)
            else -> rootFocusRequester.requestFocusWithRetry(attempts = 8)
        }
    }

    val keepScreenOn = state.isPlaying || (state.isBuffering && state.error == null) || state.wakingStatus != null
    DisposableEffect(keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) controller.setSystemControlsActive(true)
            if (event == Lifecycle.Event.ON_STOP) {
                controller.setSystemControlsActive(false)
                controller.player.pause()
                controller.savePlaybackProgress(force = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(controller) {
        onControllerBound(controller)
        onDispose {
            onControllerBound(null)
            controller.release()
        }
    }

    BackHandler(enabled = !isPip) {
        when {
            activeDrawer != OsdDrawer.NONE -> activeDrawer = OsdDrawer.NONE
            osdVisible -> osdVisible = false
            else -> onMinimizeToPip()
        }
    }

    val hdrSafe = settings.hdrSafeOsdEnabled && state.isHdrContent
    val osdTextColor = if (hdrSafe) HarborColors.HdrSafeText else HarborColors.TextPrimary
    val osdAccentColor = if (hdrSafe) HarborColors.HdrSafeAccent else HarborColors.Cyan

    val rootNavigable = !isPip && !osdVisible && activeDrawer == OsdDrawer.NONE && !modalOverlayActive && state.nextUpCountdownSec == null
    val introEndMs = if (rootNavigable) state.chapters.introEnd(state.positionMs) else null

    val containerModifier = if (isPip) {
        modifier
            .clip(RoundedCornerShape(10.dp))
            .border(2.dp, HarborColors.Cyan.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
            .background(Color.Black)
            .focusProperties {
                canFocus = false
                this.onEnter = { cancelFocusChange() }
            }
            .focusGroup()
    } else {
        modifier
            .background(Color.Black)
            .clipToBounds()
            .then(
                if (rootNavigable) {
                    Modifier
                        .focusRequester(rootFocusRequester)
                        .focusable()
                } else {
                    Modifier
                },
            )
            .onPreviewKeyEvent { keyEvent ->
                lastInteractionMs = System.currentTimeMillis()
                val native = keyEvent.nativeKeyEvent
                val keyCode = native.keyCode

                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_MENU -> {
                            osdVisible = true
                            activeDrawer = if (activeDrawer == OsdDrawer.SUBTITLES) OsdDrawer.NONE else OsdDrawer.SUBTITLES
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            controller.togglePlayPause()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            controller.player.play()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            controller.player.pause()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_STOP -> {
                            onStopPlayback()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            controller.playPrevious()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            controller.playNext()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (activeDrawer == OsdDrawer.NONE && !osdVisible && !modalOverlayActive && state.nextUpCountdownSec == null) {
                                if (native.repeatCount == 0) {
                                    centerDownTimeMs = System.currentTimeMillis()
                                } else if (System.currentTimeMillis() - centerDownTimeMs > 500L) {
                                    osdVisible = true
                                    activeDrawer = OsdDrawer.SUBTITLES
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (activeDrawer == OsdDrawer.NONE && !osdVisible && !modalOverlayActive && state.nextUpCountdownSec == null) {
                                controller.stepSeek(-1)
                                return@onPreviewKeyEvent true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (activeDrawer == OsdDrawer.NONE && !osdVisible && !modalOverlayActive && state.nextUpCountdownSec == null) {
                                controller.stepSeek(+1)
                                return@onPreviewKeyEvent true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (activeDrawer == OsdDrawer.NONE && !osdVisible && !modalOverlayActive && state.nextUpCountdownSec == null) {
                                osdVisible = true
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                } else if (keyEvent.type == KeyEventType.KeyUp) {
                    if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                        activeDrawer == OsdDrawer.NONE && !osdVisible && !modalOverlayActive && state.nextUpCountdownSec == null
                    ) {
                        val held = System.currentTimeMillis() - centerDownTimeMs
                        if (held <= 500L && introEndMs != null) {
                            controller.seekTo(introEndMs)
                        } else if (held <= 500L) {
                            controller.togglePlayPause()
                            osdVisible = true
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
    }

    BoxWithConstraints(modifier = containerModifier) {
        // Strict hardware SurfaceView video plane kept mounted across Fullscreen <-> PiP.
        // Force FIT in PiP so hardware SurfaceView never bleeds outside the 320x180dp frame.
        val effectiveAspectMode = if (isPip) AspectZoomMode.FIT else state.aspectMode
        val targetSize = remember(
            maxWidth,
            maxHeight,
            state.videoWidth,
            state.videoHeight,
            state.pixelWidthHeightRatio,
            effectiveAspectMode,
        ) {
            VideoAspectCalculator.computeSurfaceSize(
                containerWidthDp = maxWidth.value,
                containerHeightDp = maxHeight.value,
                videoWidth = state.videoWidth,
                videoHeight = state.videoHeight,
                pixelWidthHeightRatio = state.pixelWidthHeightRatio,
                aspectMode = effectiveAspectMode,
            )
        }
        val letterboxShiftDp = remember(
            isPip,
            maxWidth,
            maxHeight,
            targetSize,
            effectiveAspectMode,
            state.ultrawideSubtitleShift,
        ) {
            if (isPip) {
                0f
            } else {
                VideoAspectCalculator.computeLetterboxShiftDp(
                    containerWidthDp = maxWidth.value,
                    containerHeightDp = maxHeight.value,
                    surfaceHeightDp = targetSize.heightDp,
                    videoAspectRatio = targetSize.videoAspectRatio,
                    aspectMode = effectiveAspectMode,
                    shiftEnabled = state.ultrawideSubtitleShift,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            PlayerSurface(
                player = controller.player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier
                    .requiredSize(targetSize.widthDp.dp, targetSize.heightDp.dp)
                    .offset(y = letterboxShiftDp.dp),
            )
        }

        if (!isPip) {
            // Isolated SubtitleOverlay so 500ms position ticks do not re-render subtitles
            SubtitleOverlay(
                cuesFlow = controller.cues,
                settings = settings,
                hdrSafe = hdrSafe,
                letterboxShiftActive = letterboxShiftDp < -1f,
            )

            // Waking NAS overlay (Wake-on-LAN auto-retry)
            state.wakingStatus?.let { wakeMsg ->
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HarborColors.Surface.copy(alpha = 0.95f))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Waking NAS...", style = MaterialTheme.typography.titleLarge, color = osdAccentColor)
                    Text(wakeMsg, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                    Button(
                        onClick = {
                            controller.cancelWaking()
                            onStopPlayback()
                        },
                        modifier = Modifier.focusRequester(wakingCancelFocusRequester),
                    ) { Text("Cancel") }
                }
            }

            // Buffering indicator
            if (state.isBuffering && state.wakingStatus == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text("Buffering...", style = MaterialTheme.typography.titleMedium, color = osdTextColor)
                }
            }

            // Error overlay
            state.error?.let { err ->
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HarborColors.Surface.copy(alpha = 0.95f))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Playback Error", style = MaterialTheme.typography.titleLarge, color = HarborColors.Danger)
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                    Button(
                        onClick = onStopPlayback,
                        modifier = Modifier.focusRequester(errorBackFocusRequester),
                    ) { Text("Back") }
                }
            }

            // Additive seek pill
            state.seekPreview?.let { preview ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Bg.copy(alpha = 0.85f))
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "${AdditiveSeekController.formatDeltaLabel(preview.totalDeltaMs)}  →  ${formatDuration(preview.targetPositionMs)}",
                        style = MaterialTheme.typography.titleLarge,
                        color = osdAccentColor,
                    )
                }
            }

            // Codec Nerd-Stats Overlay
            if (state.showNerdStats) {
                NerdStatsOverlay(
                    state = state,
                    textColor = osdTextColor,
                    accentColor = osdAccentColor,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 24.dp, end = 24.dp, top = if (osdVisible) 76.dp else 24.dp),
                )
            }

            if (introEndMs != null) {
                Text(
                    text = "Press OK to skip intro",
                    style = MaterialTheme.typography.titleMedium,
                    color = osdTextColor,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(32.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HarborColors.Surface.copy(alpha = 0.92f))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }

            // Next-Up Auto-Play Card
            state.nextUpCountdownSec?.let { secs ->
                state.autoNextItem?.let { next ->
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 32.dp, bottom = if (osdVisible) 150.dp else 32.dp)
                            .width(340.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(HarborColors.Surface.copy(alpha = 0.92f))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "UP NEXT IN ${secs}s",
                            style = MaterialTheme.typography.labelMedium,
                            color = osdAccentColor,
                        )
                        Text(
                            text = listOfNotNull(next.episodeTag, next.displayTitle).joinToString(" "),
                            style = MaterialTheme.typography.titleMedium,
                            color = osdTextColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { controller.playNextNow() },
                                modifier = Modifier
                                    .focusRequester(nextUpPlayFocusRequester)
                                    .focusProperties {
                                        down = if (osdVisible) osdScrubBarFocusRequester else FocusRequester.Cancel
                                    },
                            ) { Text("Play Now") }
                            OutlinedButton(
                                onClick = { controller.dismissNextUp() },
                                modifier = Modifier.focusProperties {
                                    down = if (osdVisible) osdScrubBarFocusRequester else FocusRequester.Cancel
                                },
                            ) { Text("Cancel") }
                        }
                    }
                }
            }

            // Kodi-style bottom & top OSD
            AnimatedVisibility(
                visible = osdVisible && activeDrawer == OsdDrawer.NONE && !modalOverlayActive,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PlayerOsdOverlay(
                    state = state,
                    hdrSafe = hdrSafe,
                    textColor = osdTextColor,
                    accentColor = osdAccentColor,
                    playButtonFocusRequester = osdPlayFocusRequester,
                    stopFocusRequester = osdStopFocusRequester,
                    previousFocusRequester = osdPreviousFocusRequester,
                    nextFocusRequester = osdNextFocusRequester,
                    audioFocusRequester = osdAudioFocusRequester,
                    subtitleFocusRequester = osdSubtitleFocusRequester,
                    videoFocusRequester = osdVideoFocusRequester,
                    chaptersFocusRequester = osdChaptersFocusRequester,
                    queueFocusRequester = osdQueueFocusRequester,
                    statsFocusRequester = osdStatsFocusRequester,
                    scrubBarFocusRequester = osdScrubBarFocusRequester,
                    upFocusTarget = if (state.nextUpCountdownSec != null) nextUpPlayFocusRequester else null,
                    lastTargetFocusRequester = resolveTargetRequester(lastOsdTarget),
                    onTargetFocused = { lastOsdTarget = it },
                    onTogglePlayPause = {
                        lastInteractionMs = System.currentTimeMillis()
                        controller.togglePlayPause()
                    },
                    onStopPlayback = onStopPlayback,
                    onSkipPrevious = {
                        lastInteractionMs = System.currentTimeMillis()
                        controller.playPrevious()
                    },
                    onSkipNext = {
                        lastInteractionMs = System.currentTimeMillis()
                        controller.playNext()
                    },
                    onSeekStep = { dir ->
                        lastInteractionMs = System.currentTimeMillis()
                        controller.stepSeek(dir)
                    },
                    onOpenDrawer = { drawer ->
                        lastInteractionMs = System.currentTimeMillis()
                        activeDrawer = drawer
                    },
                    onToggleNerdStats = {
                        lastInteractionMs = System.currentTimeMillis()
                        controller.toggleNerdStats()
                    },
                )
            }

            // Side drawers (Audio / Subtitles / Video / Queue)
            if (activeDrawer != OsdDrawer.NONE) {
                key(activeDrawer) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(370.dp)
                            .background(HarborColors.Surface.copy(alpha = 0.96f))
                            .padding(18.dp)
                            .guardDialogSelectKeyUp()
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                this.onExit = { cancelFocusChange() }
                            }
                            .focusGroup(),
                    ) {
                        when (activeDrawer) {
                            OsdDrawer.AUDIO -> AudioDrawer(
                                state = state,
                                textColor = osdTextColor,
                                accentColor = osdAccentColor,
                                initialFocusRequester = drawerFocusRequester,
                                onSelectTrack = { controller.selectAudioTrack(it) },
                                onToggleEarc = { controller.toggleEarcPassthrough() },
                                onToggleNightMode = { controller.toggleNightMode() },
                                onCycleAudioOption = { controller.cycleAudioOption(it) },
                                onAdjustDelay = { controller.adjustAudioDelay(it) },
                                onResetDelay = { controller.resetAudioDelay() },
                                onClearTrackRule = { controller.resetActiveTrackRule() },
                                onClose = { activeDrawer = OsdDrawer.NONE },
                            )

                            OsdDrawer.SUBTITLES -> SubtitleDrawer(
                                state = state,
                                settings = settings,
                                textColor = osdTextColor,
                                accentColor = osdAccentColor,
                                initialFocusRequester = drawerFocusRequester,
                                onSelectTrack = { controller.selectSubtitleTrack(it) },
                                onAdjustDelay = { controller.adjustSubtitleDelay(it) },
                                onResetDelay = { controller.resetSubtitleDelay() },
                                onToggleUltrawideShift = { controller.toggleUltrawideSubtitleShift() },
                                onClearTrackRule = { controller.resetActiveTrackRule() },
                                onFontSize = { scope.launch { app.settingsRepository.setSubtitleFontSizeSp(it) } },
                                onOpacity = { scope.launch { app.settingsRepository.setSubtitleOpacity(it) } },
                                onVerticalOffset = { scope.launch { app.settingsRepository.setSubtitleVerticalOffsetFraction(it) } },
                                onCycleColor = {
                                    val presets = SubtitleColorPreset.entries
                                    val next = presets[(settings.subtitleColor.ordinal + 1) % presets.size]
                                    scope.launch { app.settingsRepository.setSubtitleColor(next) }
                                },
                                onCycleFont = {
                                    val presets = SubtitleFontPreset.entries
                                    val next = presets[(settings.subtitleFont.ordinal + 1) % presets.size]
                                    scope.launch { app.settingsRepository.setSubtitleFont(next) }
                                },
                                onCycleEdge = {
                                    val presets = SubtitleEdgePreset.entries
                                    val next = presets[(settings.subtitleEdge.ordinal + 1) % presets.size]
                                    scope.launch { app.settingsRepository.setSubtitleEdge(next) }
                                },
                                onClose = { activeDrawer = OsdDrawer.NONE },
                            )

                            OsdDrawer.VIDEO -> VideoDrawer(
                                state = state,
                                textColor = osdTextColor,
                                accentColor = osdAccentColor,
                                initialFocusRequester = drawerFocusRequester,
                                onCycleAspect = { controller.cycleAspectMode() },
                                onToggleUltrawideShift = { controller.toggleUltrawideSubtitleShift() },
                                onSetSpeed = { controller.setPlaybackSpeed(it) },
                                onToggleNerdStats = { controller.toggleNerdStats() },
                                onClose = { activeDrawer = OsdDrawer.NONE },
                            )

                            OsdDrawer.CHAPTERS -> ChaptersDrawer(
                                chapters = state.chapters,
                                current = state.chapters.at(state.positionMs),
                                textColor = osdTextColor,
                                accentColor = osdAccentColor,
                                initialFocusRequester = drawerFocusRequester,
                                onJump = { chapter ->
                                    controller.seekTo(chapter.startMs)
                                    activeDrawer = OsdDrawer.NONE
                                },
                                onClose = { activeDrawer = OsdDrawer.NONE },
                            )

                            OsdDrawer.QUEUE -> QueueDrawer(
                                state = state,
                                textColor = osdTextColor,
                                accentColor = osdAccentColor,
                                initialFocusRequester = drawerFocusRequester,
                                onJump = { idx ->
                                    controller.jumpToQueueIndex(idx)
                                    activeDrawer = OsdDrawer.NONE
                                },
                                onClose = { activeDrawer = OsdDrawer.NONE },
                            )

                            OsdDrawer.NONE -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleOverlay(
    cuesFlow: StateFlow<CueGroup>,
    settings: AppSettings,
    hdrSafe: Boolean,
    letterboxShiftActive: Boolean = false,
) {
    val context = LocalContext.current
    val cues by cuesFlow.collectAsState()
    val typeface = remember(settings.subtitleFont) {
        when (settings.subtitleFont) {
            SubtitleFontPreset.SBS_REGULAR ->
                runCatching { ResourcesCompat.getFont(context, R.font.sbs_sans_regular) }.getOrNull()
                    ?: Typeface.SANS_SERIF
            SubtitleFontPreset.SBS_BOLD ->
                runCatching { ResourcesCompat.getFont(context, R.font.sbs_sans_bold) }.getOrNull()
                    ?: Typeface.DEFAULT_BOLD
            SubtitleFontPreset.SYSTEM_SANS -> Typeface.SANS_SERIF
            SubtitleFontPreset.SYSTEM_SERIF -> Typeface.SERIF
        }
    }
    val edgeType = when (settings.subtitleEdge) {
        SubtitleEdgePreset.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleEdgePreset.DROP_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        SubtitleEdgePreset.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
    }

    AndroidView(
        factory = { ctx ->
            SubtitleView(ctx).apply {
                setApplyEmbeddedStyles(!settings.overrideEmbeddedSubtitleStyles)
                setApplyEmbeddedFontSizes(false)
            }
        },
        update = { subView ->
            subView.setApplyEmbeddedStyles(!settings.overrideEmbeddedSubtitleStyles)
            val baseRgb = if (hdrSafe) settings.subtitleColor.hdrSafeRgb else settings.subtitleColor.sdrRgb
            val alpha = (settings.subtitleOpacity * 255).toInt().coerceIn(64, 255)
            val fg = (alpha shl 24) or (baseRgb and 0x00FFFFFF)
            subView.setStyle(
                CaptionStyleCompat(
                    fg,
                    AndroidColor.TRANSPARENT,
                    AndroidColor.TRANSPARENT,
                    edgeType,
                    AndroidColor.argb(235, 0, 0, 0),
                    typeface,
                ),
            )
            subView.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, settings.subtitleFontSizeSp)
            subView.setBottomPaddingFraction(
                if (letterboxShiftActive) 0.02f else settings.subtitleVerticalOffsetFraction,
            )
            subView.setCues(cues.cues)
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OsdIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    accentColor: Color,
    textColor: Color,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) accentColor else HarborColors.SurfaceElevated.copy(alpha = 0.90f),
            focusedContainerColor = if (primary) accentColor else HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, if (primary) Color.White else accentColor), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        modifier = modifier
            .size(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (primary) HarborColors.OnAccent else textColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PlayerScrubSection(
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    chapters: List<ChapterMark>,
    textColor: Color,
    accentColor: Color,
    scrubBarFocusRequester: FocusRequester,
    upFocusTarget: FocusRequester?,
    downFocusTarget: FocusRequester,
    onFocused: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekStep: (Int) -> Unit,
) {
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val bufProgress = if (durationMs > 0L) (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        onClick = onTogglePlayPause,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.08f),
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, accentColor), shape = RoundedCornerShape(6.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(scrubBarFocusRequester)
            .focusProperties {
                up = upFocusTarget ?: FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = downFocusTarget
            }
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onSeekStep(-1)
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onSeekStep(+1)
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                false
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 5.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.18f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(bufProgress)
                    .background(Color.White.copy(alpha = 0.28f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress)
                    .background(accentColor),
            )
            if (durationMs > 0L && chapters.size > 1) {
                Canvas(Modifier.fillMaxSize()) {
                    for (chapter in chapters) {
                        if (chapter.startMs !in 1L until durationMs) continue
                        val x = size.width * (chapter.startMs.toFloat() / durationMs)
                        drawLine(Color.Black, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = listOfNotNull(formatDuration(positionMs), chapters.at(positionMs)?.title?.takeIf { chapters.size > 1 }).joinToString("  •  "),
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val remMs = (durationMs - positionMs).coerceAtLeast(0L)
        Text("-${formatDuration(remMs)} / ${formatDuration(durationMs)}", style = MaterialTheme.typography.bodyMedium, color = textColor)
    }
}

private val ENDS_AT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

@Composable
private fun PlayerOsdOverlay(
    state: PlayerUiState,
    hdrSafe: Boolean,
    textColor: Color,
    accentColor: Color,
    playButtonFocusRequester: FocusRequester,
    stopFocusRequester: FocusRequester,
    previousFocusRequester: FocusRequester,
    nextFocusRequester: FocusRequester,
    audioFocusRequester: FocusRequester,
    subtitleFocusRequester: FocusRequester,
    videoFocusRequester: FocusRequester,
    chaptersFocusRequester: FocusRequester,
    queueFocusRequester: FocusRequester,
    statsFocusRequester: FocusRequester,
    scrubBarFocusRequester: FocusRequester,
    upFocusTarget: FocusRequester?,
    lastTargetFocusRequester: FocusRequester,
    onTargetFocused: (OsdFocusTarget) -> Unit,
    onTogglePlayPause: () -> Unit,
    onStopPlayback: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekStep: (Int) -> Unit,
    onOpenDrawer: (OsdDrawer) -> Unit,
    onToggleNerdStats: () -> Unit,
) {
    val item = state.currentItem
    val endsAtText = remember(state.positionMs, state.durationMs, state.playbackSpeed) {
        val rawRem = (state.durationMs - state.positionMs).coerceAtLeast(0L)
        if (rawRem <= 0L) "" else {
            val scaledRem = (rawRem / state.playbackSpeed.coerceAtLeast(0.25f)).toLong()
            val endTime = Instant.ofEpochMilli(System.currentTimeMillis() + scaledRem)
                .atZone(ZoneId.systemDefault())
            "Ends at ${ENDS_AT_FORMATTER.format(endTime)}"
        }
    }
    var focusedActionLabel by remember { mutableStateOf(if (state.isPlaying) "Pause" else "Play") }

    Box(modifier = Modifier.fillMaxSize()) {
        // Compact top title bar
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(HarborColors.Bg.copy(alpha = 0.84f), Color.Transparent)))
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item?.displayTitle ?: "Playing",
                    style = MaterialTheme.typography.titleLarge,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val effectiveHdrBadge = state.nerdStats.hdrProfile.ifBlank { item?.item?.hdrFormat.orEmpty() }
                val sub = listOfNotNull(
                    effectiveHdrBadge.takeIf { it.isNotBlank() },
                    state.nerdStats.resolution.takeIf { it.isNotBlank() },
                    if (state.afrStatus.active) "${String.format(Locale.US, "%.2f", state.afrStatus.displayHz)}Hz AFR" else null,
                    if (hdrSafe) "HDR-Safe" else null,
                ).joinToString("  •  ")
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = accentColor)
                }
            }
            if (endsAtText.isNotBlank()) {
                Text(endsAtText, style = MaterialTheme.typography.titleMedium, color = textColor)
            }
        }

        // Compact bottom scrub + icon-only action buttons
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Bg.copy(alpha = 0.90f))))
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerScrubSection(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                bufferedPositionMs = state.bufferedPositionMs,
                chapters = state.chapters,
                textColor = textColor,
                accentColor = accentColor,
                scrubBarFocusRequester = scrubBarFocusRequester,
                upFocusTarget = upFocusTarget,
                downFocusTarget = lastTargetFocusRequester,
                onFocused = { focusedActionLabel = "Seek (Left / Right)" },
                onTogglePlayPause = onTogglePlayPause,
                onSeekStep = onSeekStep,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .focusGroup(),
                ) {
                    item {
                        val label = if (state.isPlaying) "Pause" else "Play"
                        OsdIconButton(
                            icon = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = label,
                            primary = true,
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = label
                                onTargetFocused(OsdFocusTarget.PLAY)
                            },
                            onClick = onTogglePlayPause,
                            modifier = Modifier
                                .focusRequester(playButtonFocusRequester)
                                .focusProperties {
                                    left = FocusRequester.Cancel
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        OsdIconButton(
                            icon = Icons.Default.Stop,
                            contentDescription = "Stop",
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = "Stop"
                                onTargetFocused(OsdFocusTarget.STOP)
                            },
                            onClick = onStopPlayback,
                            modifier = Modifier
                                .focusRequester(stopFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        val prevLabel = if (state.currentIndex > 0) "Previous" else "Restart"
                        OsdIconButton(
                            icon = Icons.Default.SkipPrevious,
                            contentDescription = prevLabel,
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = prevLabel
                                onTargetFocused(OsdFocusTarget.PREVIOUS)
                            },
                            onClick = onSkipPrevious,
                            modifier = Modifier
                                .focusRequester(previousFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        val nextLabel = if (state.canSkipNext) "Next" else "No Next Item"
                        OsdIconButton(
                            icon = Icons.Default.SkipNext,
                            contentDescription = nextLabel,
                            accentColor = accentColor,
                            textColor = if (state.canSkipNext) textColor else textColor.copy(alpha = 0.45f),
                            onFocused = {
                                focusedActionLabel = nextLabel
                                onTargetFocused(OsdFocusTarget.NEXT)
                            },
                            onClick = onSkipNext,
                            modifier = Modifier
                                .focusRequester(nextFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        OsdIconButton(
                            icon = Icons.Default.Audiotrack,
                            contentDescription = "Audio Tracks",
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = "Audio Tracks"
                                onTargetFocused(OsdFocusTarget.AUDIO)
                            },
                            onClick = { onOpenDrawer(OsdDrawer.AUDIO) },
                            modifier = Modifier
                                .focusRequester(audioFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        OsdIconButton(
                            icon = Icons.Default.Subtitles,
                            contentDescription = "Subtitles",
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = "Subtitles"
                                onTargetFocused(OsdFocusTarget.SUBTITLES)
                            },
                            onClick = { onOpenDrawer(OsdDrawer.SUBTITLES) },
                            modifier = Modifier
                                .focusRequester(subtitleFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    item {
                        OsdIconButton(
                            icon = Icons.Default.AspectRatio,
                            contentDescription = "Video & Codec",
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = "Video & Codec"
                                onTargetFocused(OsdFocusTarget.VIDEO)
                            },
                            onClick = { onOpenDrawer(OsdDrawer.VIDEO) },
                            modifier = Modifier
                                .focusRequester(videoFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                },
                        )
                    }
                    if (state.chapters.size > 1) {
                        item {
                            OsdIconButton(
                                icon = Icons.Default.Bookmarks,
                                contentDescription = "Chapters",
                                accentColor = accentColor,
                                textColor = textColor,
                                onFocused = {
                                    focusedActionLabel = "Chapters"
                                    onTargetFocused(OsdFocusTarget.CHAPTERS)
                                },
                                onClick = { onOpenDrawer(OsdDrawer.CHAPTERS) },
                                modifier = Modifier
                                    .focusRequester(chaptersFocusRequester)
                                    .focusProperties {
                                        up = scrubBarFocusRequester
                                        down = FocusRequester.Cancel
                                    },
                            )
                        }
                    }
                    if (state.queue.size > 1) {
                        item {
                            val qLabel = "Queue (${state.currentIndex + 1}/${state.queue.size})"
                            OsdIconButton(
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = qLabel,
                                accentColor = accentColor,
                                textColor = textColor,
                                onFocused = {
                                    focusedActionLabel = qLabel
                                    onTargetFocused(OsdFocusTarget.QUEUE)
                                },
                                onClick = { onOpenDrawer(OsdDrawer.QUEUE) },
                                modifier = Modifier
                                    .focusRequester(queueFocusRequester)
                                    .focusProperties {
                                        up = scrubBarFocusRequester
                                        down = FocusRequester.Cancel
                                    },
                            )
                        }
                    }
                    item {
                        OsdIconButton(
                            icon = Icons.Default.Info,
                            contentDescription = "Codec Stats",
                            accentColor = accentColor,
                            textColor = textColor,
                            onFocused = {
                                focusedActionLabel = if (state.showNerdStats) "Hide Stats" else "Codec Stats"
                                onTargetFocused(OsdFocusTarget.STATS)
                            },
                            onClick = onToggleNerdStats,
                            modifier = Modifier
                                .focusRequester(statsFocusRequester)
                                .focusProperties {
                                    up = scrubBarFocusRequester
                                    down = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                },
                        )
                    }
                }

                Text(
                    text = focusedActionLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = accentColor,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun NerdStatsOverlay(
    state: PlayerUiState,
    textColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val s = state.nerdStats
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Bg.copy(alpha = 0.82f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("CODEC NERD STATS", style = MaterialTheme.typography.labelMedium, color = accentColor)
        val audioOutputLabel = when {
            s.audioDecoderName.contains("Passthrough", ignoreCase = true) -> "eARC Passthrough"
            state.earcPassthrough -> "Local PCM (eARC fallback)"
            else -> "Local PCM"
        }
        val lines = listOf(
            "Video Decoder: ${s.videoDecoderName.ifBlank { "—" }} (${if (s.isHardwareVideo) "HW" else "SW"})",
            "Video: ${s.videoCodec.ifBlank { "—" }} • ${s.resolution.ifBlank { "—" }} (${String.format(Locale.US, "%.2f", state.videoAspectRatio)}:1) • ${String.format(Locale.US, "%.3f", s.fps)} fps",
            "HDR / Bitrate: ${s.hdrProfile.ifBlank { "SDR" }} • ${if (s.bitrateKbps > 0) "${s.bitrateKbps} kbps" else "—"} • Drops: ${s.droppedFrames}",
            "Audio Decoder: ${s.audioDecoderName.ifBlank { "—" }} ($audioOutputLabel)",
            "Audio: ${s.audioCodec.ifBlank { "—" }} • ${s.audioChannels}ch • ${s.audioSampleRateHz} Hz",
            "Audio Out: " + listOfNotNull(
                "${s.audioOutputChannels}ch",
                state.audioOutput?.let { if (it.device == null) "${it.kind.label} (mix only)" else it.kind.label },
                "Night Mode ${if (state.nightModeEnabled) "on" else "off"}",
                s.dolbyFullRange?.let { if (it) "Dolby compression off" else "Dolby compression on (couldn't turn it off)" },
            ).joinToString(" • "),
            "Buffer / AFR: ${s.bufferedSeconds}s • ${String.format(Locale.US, "%.1f", s.currentMbps)} Mbps (pk ${String.format(Locale.US, "%.1f", s.peakMbps)}) • ${if (state.afrStatus.active) state.afrStatus.modeLabel else "AFR Off"}",
        )
        lines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = textColor,
            )
        }
        if (s.throughputHistoryMbps.size >= 2) {
            Spacer(Modifier.height(4.dp))
            BufferSparkline(
                samples = s.throughputHistoryMbps,
                peakMbps = s.peakMbps,
                accentColor = accentColor,
                modifier = Modifier
                    .width(260.dp)
                    .height(46.dp),
            )
        }
    }
}

@Composable
private fun BufferSparkline(
    samples: List<Float>,
    peakMbps: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        val gridColor = Color.White.copy(alpha = 0.14f)
        drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), strokeWidth = 1f)

        val maxVal = maxOf(peakMbps, 10f)
        val count = samples.size
        if (count < 2) return@Canvas
        val stepX = size.width / (count - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        samples.forEachIndexed { i, mbps ->
            val x = i * stepX
            val y = size.height - ((mbps / maxVal).coerceIn(0f, 1f) * size.height)
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo((count - 1) * stepX, size.height)
        fillPath.close()

        drawPath(fillPath, color = accentColor.copy(alpha = 0.22f))
        drawPath(linePath, color = accentColor, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun AudioDrawer(
    state: PlayerUiState,
    textColor: Color,
    accentColor: Color,
    initialFocusRequester: FocusRequester,
    onSelectTrack: (com.harbor.tv.player.TrackOption) -> Unit,
    onToggleEarc: () -> Unit,
    onToggleNightMode: () -> Unit,
    onCycleAudioOption: (AudioOption<*>) -> Unit,
    onAdjustDelay: (Long) -> Unit,
    onResetDelay: () -> Unit,
    onClearTrackRule: () -> Unit,
    onClose: () -> Unit,
) {
    // With eARC on, tracks the soundbar can't take are still decoded and mixed here
    val passedThrough = state.nerdStats.audioDecoderName == CodecStatsResolver.PASSTHROUGH_LABEL
    var showMix by remember { mutableStateOf(false) }
    var mixWasShown by remember { mutableStateOf(false) }
    val mixRowFocusRequester = remember { FocusRequester() }
    // Kept here so the row that opened the mix is still in view, and can take the highlight, on the way back
    val listState = rememberLazyListState()
    LaunchedEffect(showMix) {
        if (showMix) {
            mixWasShown = true
            initialFocusRequester.requestFocusWithRetry(attempts = 8)
        } else if (mixWasShown && !mixRowFocusRequester.requestFocusWithRetry(attempts = 8)) {
            initialFocusRequester.requestFocusWithRetry(attempts = 8)
        }
    }
    BackHandler(enabled = showMix) { showMix = false }
    if (showMix) {
        SoundMixPage(state, textColor, accentColor, initialFocusRequester, onCycleAudioOption, onBack = { showMix = false })
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Audio", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(onClick = onClose, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Close") }
        }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            item {
                Text("TRACKS", style = MaterialTheme.typography.labelMedium, color = accentColor)
            }
            itemsIndexed(state.audioTracks) { idx, tr ->
                DrawerTrackRow(
                    title = "${tr.label} (${tr.language.uppercase()})",
                    subtitle = tr.codecInfo,
                    selected = tr.selected,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onSelectTrack(tr) },
                    modifier = if (idx == 0) Modifier.focusRequester(initialFocusRequester) else Modifier,
                )
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text("OUTPUT & SYNC", style = MaterialTheme.typography.labelMedium, color = accentColor)
            }
            if (state.passthroughAllowed) {
                item {
                    Button(
                        onClick = onToggleEarc,
                        scale = ButtonDefaults.scale(focusedScale = 1.02f),
                        modifier = if (state.audioTracks.isEmpty()) {
                            Modifier.fillMaxWidth().focusRequester(initialFocusRequester)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    ) {
                        Text(if (state.earcPassthrough) "eARC Passthrough: ON" else "eARC Passthrough: OFF (PCM)")
                    }
                }
            }
            item {
                val nightSubtitle = when {
                    passedThrough -> "Turn off eARC Passthrough to enable DRC"
                    state.nightModeEnabled -> "Compressing peaks & lifting dialogue"
                    else -> "Compress loud peaks for late-night viewing"
                }
                DrawerTrackRow(
                    title = "Night Mode (DRC): ${if (state.nightModeEnabled) "ON" else "OFF"}",
                    subtitle = nightSubtitle,
                    selected = state.nightModeEnabled && !passedThrough,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onToggleNightMode,
                    modifier = if (state.audioTracks.isEmpty() && !state.passthroughAllowed) {
                        Modifier.focusRequester(initialFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Sync: ${state.audioDelayMs} ms", style = MaterialTheme.typography.bodyMedium, color = textColor)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { onAdjustDelay(-50L) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("-50") }
                            OutlinedButton(onClick = { onAdjustDelay(+50L) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("+50") }
                            OutlinedButton(
                                onClick = onResetDelay,
                                enabled = state.audioDelayMs != 0L,
                                scale = ButtonDefaults.scale(focusedScale = 1.02f),
                            ) { Text("0") }
                        }
                    }
                    if (state.earcPassthrough) {
                        Text(
                            text = "Note: Audio sync delay applies during Local PCM decode.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HarborColors.TextSecondary,
                        )
                    }
                }
            }
            state.audioOutput?.takeIf { !passedThrough }?.let { output ->
                item {
                    DrawerTrackRow(
                        title = "Sound Mix",
                        subtitle = "Speaker layout and levels for ${output.kind.label}",
                        selected = false,
                        textColor = textColor,
                        accentColor = accentColor,
                        onClick = { showMix = true },
                        modifier = Modifier.focusRequester(mixRowFocusRequester),
                    )
                }
            }
            state.activeTrackRuleScope?.let { scopeLabel ->
                item {
                    OutlinedButton(
                        onClick = {
                            runCatching { initialFocusRequester.requestFocus() }
                            onClearTrackRule()
                        },
                        scale = ButtonDefaults.scale(focusedScale = 1.02f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear $scopeLabel")
                    }
                }
            }
        }
    }
}

/** The Audio panel's second page. Back returns to the first. */
@Composable
private fun SoundMixPage(
    state: PlayerUiState,
    textColor: Color,
    accentColor: Color,
    firstFocusRequester: FocusRequester,
    onCycleOption: (AudioOption<*>) -> Unit,
    onBack: () -> Unit,
) {
    val options = listOf(SPEAKER_LAYOUT_OPTION) + SOUND_LEVEL_OPTIONS + SOUND_RANGE_OPTION
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Sound Mix", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(onClick = onBack, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Back") }
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            item {
                Text(
                    text = "FOR ${state.audioOutput?.kind?.label.orEmpty().uppercase()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                )
            }
            itemsIndexed(options) { index, option ->
                DrawerTrackRow(
                    title = "${option.title}: ${option.valueText(state.audioProfile)}",
                    subtitle = "",
                    selected = false,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onCycleOption(option) },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun SubtitleDrawer(
    state: PlayerUiState,
    settings: AppSettings,
    textColor: Color,
    accentColor: Color,
    initialFocusRequester: FocusRequester,
    onSelectTrack: (com.harbor.tv.player.TrackOption?) -> Unit,
    onAdjustDelay: (Long) -> Unit,
    onResetDelay: () -> Unit,
    onToggleUltrawideShift: () -> Unit,
    onClearTrackRule: () -> Unit,
    onFontSize: (Float) -> Unit,
    onOpacity: (Float) -> Unit,
    onVerticalOffset: (Float) -> Unit,
    onCycleColor: () -> Unit,
    onCycleFont: () -> Unit,
    onCycleEdge: () -> Unit,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Subtitles", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(onClick = onClose, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Close") }
        }

        val selectedSubIdx = state.subtitleTracks.indexOfFirst { it.selected }
        val noneSelected = selectedSubIdx < 0
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            item {
                Text("TRACKS", style = MaterialTheme.typography.labelMedium, color = accentColor)
            }
            item {
                DrawerTrackRow(
                    title = "Off",
                    subtitle = "Disable subtitles",
                    selected = noneSelected,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onSelectTrack(null) },
                    modifier = if (noneSelected) Modifier.focusRequester(initialFocusRequester) else Modifier,
                )
            }
            itemsIndexed(state.subtitleTracks) { idx, tr ->
                DrawerTrackRow(
                    title = "${tr.label} (${tr.language.uppercase()})",
                    subtitle = tr.codecInfo,
                    selected = tr.selected,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onSelectTrack(tr) },
                    modifier = if (idx == selectedSubIdx) Modifier.focusRequester(initialFocusRequester) else Modifier,
                )
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text("TIMING & STYLE", style = MaterialTheme.typography.labelMedium, color = accentColor)
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Delay: ${state.subtitleDelayMs} ms", style = MaterialTheme.typography.bodyMedium, color = textColor)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onAdjustDelay(-100L) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("-100") }
                        OutlinedButton(onClick = { onAdjustDelay(+100L) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("+100") }
                        OutlinedButton(
                            onClick = onResetDelay,
                            enabled = state.subtitleDelayMs != 0L,
                            scale = ButtonDefaults.scale(focusedScale = 1.02f),
                        ) { Text("0") }
                    }
                }
            }
            item {
                DrawerTrackRow(
                    title = "Color: ${settings.subtitleColor.label}",
                    subtitle = "Press OK to cycle",
                    selected = false,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onCycleColor,
                )
            }
            item {
                DrawerTrackRow(
                    title = "Font: ${settings.subtitleFont.label}",
                    subtitle = "Press OK to cycle",
                    selected = false,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onCycleFont,
                )
            }
            item {
                DrawerTrackRow(
                    title = "Outline: ${settings.subtitleEdge.label}",
                    subtitle = "Press OK to cycle",
                    selected = false,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onCycleEdge,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Size ${settings.subtitleFontSizeSp.toInt()}sp", style = MaterialTheme.typography.bodyMedium, color = textColor, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onFontSize(settings.subtitleFontSizeSp - 2f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("-") }
                    OutlinedButton(onClick = { onFontSize(settings.subtitleFontSizeSp + 2f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("+") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Opacity ${(settings.subtitleOpacity * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = textColor, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onOpacity(settings.subtitleOpacity - 0.1f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("-") }
                    OutlinedButton(onClick = { onOpacity(settings.subtitleOpacity + 0.1f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("+") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Height ${(settings.subtitleVerticalOffsetFraction * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = textColor, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onVerticalOffset(settings.subtitleVerticalOffsetFraction - 0.02f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Dn") }
                    OutlinedButton(onClick = { onVerticalOffset(settings.subtitleVerticalOffsetFraction + 0.02f) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Up") }
                }
            }
            item {
                DrawerTrackRow(
                    title = "Ultrawide Caption Shift: ${if (state.ultrawideSubtitleShift) "ON" else "OFF"}",
                    subtitle = "Shifts 2.39:1 picture up so captions sit in lower black bar",
                    selected = state.ultrawideSubtitleShift,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onToggleUltrawideShift,
                )
            }
            state.activeTrackRuleScope?.let { scopeLabel ->
                item {
                    OutlinedButton(
                        onClick = {
                            runCatching { initialFocusRequester.requestFocus() }
                            onClearTrackRule()
                        },
                        scale = ButtonDefaults.scale(focusedScale = 1.02f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear $scopeLabel")
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoDrawer(
    state: PlayerUiState,
    textColor: Color,
    accentColor: Color,
    initialFocusRequester: FocusRequester,
    onCycleAspect: () -> Unit,
    onToggleUltrawideShift: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onToggleNerdStats: () -> Unit,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Video & Codec", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(onClick = onClose, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Close") }
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            item {
                Button(
                    onClick = onCycleAspect,
                    scale = ButtonDefaults.scale(focusedScale = 1.02f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(initialFocusRequester),
                ) {
                    val ar = String.format(Locale.US, "%.2f", state.videoAspectRatio)
                    Text("Aspect: ${state.aspectMode.label} ($ar:1)")
                }
            }
            item {
                DrawerTrackRow(
                    title = "Ultrawide Caption Shift: ${if (state.ultrawideSubtitleShift) "ON" else "OFF"}",
                    subtitle = "Lift 2.39:1 frame to bottom-bar captions",
                    selected = state.ultrawideSubtitleShift,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = onToggleUltrawideShift,
                )
            }
            item {
                Button(
                    onClick = onToggleNerdStats,
                    scale = ButtonDefaults.scale(focusedScale = 1.02f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.showNerdStats) "Nerd-Stats Overlay: ON" else "Nerd-Stats Overlay: OFF")
                }
            }
            item {
                Text("Speed: ${state.playbackSpeed}x", color = accentColor, style = MaterialTheme.typography.titleMedium)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                        OutlinedButton(onClick = { onSetSpeed(spd) }, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("${spd}x") }
                    }
                }
            }
            item {
                Text(
                    text = if (state.afrStatus.active) "AFR Active: ${state.afrStatus.modeLabel}" else "AFR: Inactive / Standby",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor,
                )
            }
        }
    }
}

@Composable
private fun ChaptersDrawer(
    chapters: List<ChapterMark>,
    current: ChapterMark?,
    textColor: Color,
    accentColor: Color,
    initialFocusRequester: FocusRequester,
    onJump: (ChapterMark) -> Unit,
    onClose: () -> Unit,
) {
    // Focus starts on the chapter playing when the list opened, and doesn't move as playback goes on
    val initial = remember { chapters.indexOf(current).coerceAtLeast(0) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Chapters", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(onClick = onClose, scale = ButtonDefaults.scale(focusedScale = 1.02f)) { Text("Close") }
        }
        LazyColumn(
            state = rememberLazyListState(initialFirstVisibleItemIndex = initial),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(chapters) { idx, chapter ->
                DrawerTrackRow(
                    title = chapter.title,
                    subtitle = formatDuration(chapter.startMs),
                    selected = chapter == current,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onJump(chapter) },
                    modifier = if (idx == initial) Modifier.focusRequester(initialFocusRequester) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun QueueDrawer(
    state: PlayerUiState,
    textColor: Color,
    accentColor: Color,
    initialFocusRequester: FocusRequester,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = state.currentIndex.coerceIn(0, (state.queue.size - 1).coerceAtLeast(0)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Playback Queue", style = MaterialTheme.typography.titleLarge, color = textColor)
            OutlinedButton(
                onClick = onClose,
                scale = ButtonDefaults.scale(focusedScale = 1.02f),
                modifier = if (state.queue.isEmpty()) Modifier.focusRequester(initialFocusRequester) else Modifier,
            ) { Text("Close") }
        }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(state.queue, key = { idx, entry -> "${entry.item.fingerprint}_$idx" }) { idx, entry ->
                DrawerTrackRow(
                    title = "${idx + 1}. ${listOfNotNull(entry.episodeTag, entry.displayTitle).joinToString(" ")}",
                    subtitle = formatDuration(entry.effectiveDurationMs),
                    selected = idx == state.currentIndex,
                    textColor = textColor,
                    accentColor = accentColor,
                    onClick = { onJump(idx) },
                    modifier = if (idx == state.currentIndex) Modifier.focusRequester(initialFocusRequester) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun DrawerTrackRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    textColor: Color,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) HarborColors.SurfaceElevated else HarborColors.Bg,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, accentColor), shape = RoundedCornerShape(8.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = (if (selected) "✓ " else "") + title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) accentColor else textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
            }
        }
    }
}
