package com.harbor.tv.player

import android.app.Activity
import android.media.session.MediaSession
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.extractor.metadata.Chapter
import com.harbor.tv.HarborApplication
import com.harbor.tv.cast.isCast
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.db.TrackRuleOverrideEntity
import com.harbor.tv.data.settings.AppSettings
import com.harbor.tv.data.settings.AudioOption
import com.harbor.tv.data.settings.AudioOutputProfile
import com.harbor.tv.data.settings.allowsPassthrough
import com.harbor.tv.data.settings.audioProfile
import com.harbor.tv.sources.WakeOnLanClient
import com.harbor.tv.sources.smb.SmbDataSource
import com.harbor.tv.sources.upnp.SubtitleResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

enum class AspectZoomMode(val label: String) {
    FIT("Auto / Fit (16:9)"),
    FILL("Zoom / Fill"),
    STRETCH("Stretch 16:9"),
    ORIGINAL("Original (90%)");

    companion object {
        fun fromId(id: String?): AspectZoomMode =
            entries.firstOrNull { it.name == id } ?: FIT
    }
}

data class TrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val codecInfo: String,
    val selected: Boolean,
)

data class CodecNerdStats(
    val videoDecoderName: String = "",
    val isHardwareVideo: Boolean = true,
    val resolution: String = "",
    val videoCodec: String = "",
    val hdrProfile: String = "",
    val fps: Float = 0f,
    val bitrateKbps: Int = 0,
    val droppedFrames: Int = 0,
    val audioDecoderName: String = "",
    val audioCodec: String = "",
    val audioChannels: Int = 0,
    val audioSampleRateHz: Int = 0,
    val audioOutputChannels: Int = 0,
    /** Whether Harbor turned off a Dolby track's own compression; null when no Dolby track was decoded here. */
    val dolbyFullRange: Boolean? = null,
    val bufferedSeconds: Long = 0L,
    val currentMbps: Float = 0f,
    val peakMbps: Float = 0f,
    val throughputHistoryMbps: List<Float> = emptyList(),
)

data class PlayerUiState(
    val queue: List<MediaItemWithDetails> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val wakingStatus: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val error: String? = null,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val audioDelayMs: Long = 0L,
    val subtitleDelayMs: Long = 0L,
    val earcPassthrough: Boolean = false,
    /** False while an output is chosen that Harbor always decodes for. */
    val passthroughAllowed: Boolean = true,
    val aspectMode: AspectZoomMode = AspectZoomMode.FIT,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val pixelWidthHeightRatio: Float = 1f,
    val playbackSpeed: Float = 1.0f,
    val showNerdStats: Boolean = false,
    val nerdStats: CodecNerdStats = CodecNerdStats(),
    val afrStatus: AfrStatus = AfrStatus(),
    val seekPreview: SeekPreview? = null,
    val nextUpCountdownSec: Int? = null,
    val isHdrContent: Boolean = false,
    val ultrawideSubtitleShift: Boolean = false,
    val nightModeEnabled: Boolean = false,
    val audioOutput: AudioOutput? = null,
    val audioProfile: AudioOutputProfile = AudioOutputProfile(),
    val activeTrackRuleScope: String? = null,
    val isPlaylist: Boolean = false,
    val chapters: List<ChapterMark> = emptyList(),
    /** The last title ended and nothing follows it, so the player can close. */
    val finished: Boolean = false,
) {
    val currentItem: MediaItemWithDetails? get() = queue.getOrNull(currentIndex)
    val nextItem: MediaItemWithDetails? get() = queue.getOrNull(currentIndex + 1)
    /** What starts by itself when this title ends. */
    val autoNextItem: MediaItemWithDetails?
        get() = nextItem.takeIf { isPlaylist || currentItem?.item?.mediaType != MediaKind.MOVIE }
    val canSkipPrevious: Boolean get() = queue.isNotEmpty()
    val canSkipNext: Boolean get() = currentIndex < queue.lastIndex
    val videoAspectRatio: Float
        get() {
            val sar = pixelWidthHeightRatio.takeIf { it > 0.1f } ?: 1f
            return if (videoWidth > 0 && videoHeight > 0) (videoWidth.toFloat() * sar) / videoHeight.toFloat() else 16f / 9f
        }
}

@UnstableApi
class HarborPlayerController(
    private val app: HarborApplication,
    private val scope: CoroutineScope,
    private val activityProvider: () -> Activity?,
    private val rootViewProvider: () -> View?,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val audioMixProcessor = AudioMixProcessor()
    private val audioDelayProcessor = AudioDelayProcessor()
    private val afrController = AutoFrameRateController()
    private val additiveSeeker = AdditiveSeekController()
    private val frameRateEstimator = CodecStatsResolver.FrameRateEstimator()

    @Volatile
    private var earcEnabled: Boolean = false
    @Volatile
    private var fullRangeAudio: Boolean = true
    @Volatile
    private var forceDvBaseLayer: Boolean = false
    @Volatile
    private var preferHdr10: Boolean = false

    private val renderersFactory = HarborRenderersFactory(
        context = app,
        earcPassthroughProvider = { earcEnabled },
        fullRangeProvider = { fullRangeAudio },
        audioMixProcessor = audioMixProcessor,
        audioDelayProcessor = audioDelayProcessor,
    )

    private val bufferHealthTracker = BufferHealthTracker()
    private val hybridDataSourceFactory = HybridDataSourceFactory(app, bufferHealthTracker)
    private val extractorsFactory = HarborExtractorsFactory { format ->
        forceDvBaseLayer || (preferHdr10 && VideoFormatSanitizer.hasHdr10BaseLayer(format))
    }
    private val trackSelector = DefaultTrackSelector(app)

    val player: ExoPlayer = ExoPlayer.Builder(app, renderersFactory)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(DefaultMediaSourceFactory(hybridDataSourceFactory, extractorsFactory))
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _cues = MutableStateFlow(CueGroup.EMPTY_TIME_ZERO)
    val cues: StateFlow<CueGroup> = _cues.asStateFlow()

    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var positionLoopJob: Job? = null
    private var seekCommitJob: Job? = null
    private var wolJob: Job? = null
    private var audioSettingsJob: Job? = null
    private var wolAttemptedForFp: String? = null
    private var dvStallWatchdogJob: Job? = null
    private var dvFallbackAttemptedForFp: String? = null
    private var firstVideoFrameRendered: Boolean = false
    private var activeVideoIsDolbyVision: Boolean = false
    private var activeResumeFlag: Boolean = true
    private var lastVideoFormat: Format? = null
    private var lastVideoDecoderName: String = ""
    private var containerFps: Float = 0f
    private var afrAppliedForCurrentItem: Boolean = false
    private var afrAppliedWithValidSurface: Boolean = false
    private var lastAppliedAfrFps: Float = 0f
    private var nextUpDismissedForIndex: Int = -1
    private var lastSavedEpochMs: Long = 0L
    private var preferredDeviceId: Int? = null
    private var restoredTracksForFp: String? = null
    @Volatile
    private var released: Boolean = false

    private val frameMetadataListener = VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
        frameRateEstimator.onFrame(presentationTimeUs)
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
            if (!isPlaying && player.playbackState != Player.STATE_ENDED) {
                savePlaybackProgress(force = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.value = _state.value.copy(
                isBuffering = playbackState == Player.STATE_BUFFERING,
                durationMs = player.duration.coerceAtLeast(0L),
            )
            if (playbackState == Player.STATE_ENDED) {
                markWatchedAndAdvance()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (!released && events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                mediaSession.update(_state.value.currentItem?.displayTitle.orEmpty(), _state.value.canSkipNext)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateTrackLists(tracks)
            applySavedTracksIfNeeded(tracks)
        }

        override fun onCues(cueGroup: CueGroup) {
            _cues.value = cueGroup
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val stats = _state.value.nerdStats
                val sar = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
                _state.value = _state.value.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height,
                    pixelWidthHeightRatio = sar,
                    nerdStats = stats.copy(resolution = "${videoSize.width}x${videoSize.height}"),
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            dvStallWatchdogJob?.cancel()
            dvStallWatchdogJob = null
            // A live stream paused for too long: its old position is gone, so carry on from live
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            val item = _state.value.currentItem?.item
            if (item != null &&
                activeVideoIsDolbyVision &&
                !forceDvBaseLayer &&
                !firstVideoFrameRendered &&
                dvFallbackAttemptedForFp != item.fingerprint &&
                isVideoDecoderError(error)
            ) {
                Log.w(TAG, "Dolby Vision decoder failed (${error.errorCodeName}); falling back to HDR10/SDR base layer")
                triggerDvBaseLayerFallback(_state.value.currentIndex, item.fingerprint)
                return
            }

            val isIoError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                WakeOnLanClient.isNetworkReachabilityError(error.cause)

            if (item != null && isIoError && wolAttemptedForFp != item.fingerprint) {
                wolJob?.cancel()
                wolJob = scope.launch {
                    val source = app.database.mediaSourceDao().getById(item.sourceId)
                    if (source != null && source.macAddress.isNotBlank()) {
                        wolAttemptedForFp = item.fingerprint
                        val targetPort = if (source.type == SourceType.SMB) {
                            source.port.takeIf { it > 0 } ?: 445
                        } else {
                            source.port.takeIf { it > 0 } ?: 80
                        }
                        for (attempt in 1..10) {
                            _state.value = _state.value.copy(
                                wakingStatus = "Waking ${source.name}... (${attempt * 3}s / 30s)",
                                isBuffering = false,
                                error = null,
                            )
                            if (attempt == 1 || attempt == 4) {
                                WakeOnLanClient.sendMagicPacket(source.macAddress)
                            }
                            if (source.host.isNotBlank() && WakeOnLanClient.isHostReachable(source.host, targetPort, 2_000)) {
                                _state.value = _state.value.copy(wakingStatus = null)
                                loadIndex(_state.value.currentIndex, resume = activeResumeFlag)
                                return@launch
                            }
                            delay(3_000L)
                        }
                    }
                    _state.value = _state.value.copy(
                        wakingStatus = null,
                        error = "${error.errorCodeName}: ${error.localizedMessage ?: "Playback failed"}",
                        isBuffering = false,
                    )
                }
            } else {
                _state.value = _state.value.copy(
                    wakingStatus = null,
                    error = "${error.errorCodeName}: ${error.localizedMessage ?: "Playback failed"}",
                    isBuffering = false,
                )
            }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Log.i(
                TAG,
                "Video decoder initialized: $decoderName (dv=$activeVideoIsDolbyVision, forceBase=$forceDvBaseLayer)",
            )
            lastVideoDecoderName = decoderName
            val isHw = CodecStatsResolver.isHardwareVideoDecoder(decoderName)
            _state.value = _state.value.copy(
                nerdStats = _state.value.nerdStats.copy(
                    videoDecoderName = decoderName,
                    isHardwareVideo = isHw,
                ),
            )
            reconcileVideoStats()
            maybeArmDvStallWatchdog()
        }

        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long,
        ) {
            firstVideoFrameRendered = true
            dvStallWatchdogJob?.cancel()
            dvStallWatchdogJob = null
            val renderedSurface = output as? Surface
            val currentFps = _state.value.nerdStats.fps.takeIf { it > 1f } ?: containerFps
            if (currentFps > 1f && (!afrAppliedForCurrentItem || (!afrAppliedWithValidSurface && renderedSurface?.isValid == true))) {
                applyAfrForFps(currentFps, explicitSurface = renderedSurface)
            }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            _state.value = _state.value.copy(
                nerdStats = _state.value.nerdStats.copy(audioDecoderName = decoderName),
            )
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            lastVideoFormat = format
            activeVideoIsDolbyVision = format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
            containerFps = format.frameRate.takeIf { it > 0f } ?: 0f
            val measuredFps = frameRateEstimator.estimateFps()
            val fps = when {
                frameRateEstimator.sampleCount >= 12 && measuredFps > 1f -> measuredFps
                containerFps > 0f -> containerFps
                measuredFps > 1f -> measuredFps
                else -> _state.value.nerdStats.fps
            }
            val bitrate = if (format.bitrate > 0) {
                format.bitrate / 1000
            } else {
                _state.value.nerdStats.bitrateKbps.takeIf { it > 0 } ?: estimateBitrateKbps(_state.value.currentItem)
            }
            val stats = _state.value.nerdStats.copy(
                fps = fps,
                bitrateKbps = bitrate,
                resolution = if (format.width > 0 && format.height > 0) "${format.width}x${format.height}" else _state.value.nerdStats.resolution,
            )
            val seedW = if (_state.value.videoWidth == 0 && format.width > 0) format.width else _state.value.videoWidth
            val seedH = if (_state.value.videoHeight == 0 && format.height > 0) format.height else _state.value.videoHeight
            val seedSar = if (_state.value.videoWidth == 0 && format.pixelWidthHeightRatio > 0f) {
                format.pixelWidthHeightRatio
            } else {
                _state.value.pixelWidthHeightRatio
            }
            _state.value = _state.value.copy(
                videoWidth = seedW,
                videoHeight = seedH,
                pixelWidthHeightRatio = seedSar,
                nerdStats = stats,
            )
            reconcileVideoStats()
            maybeArmDvStallWatchdog()

            if (fps > 1f) {
                applyAfrForFps(fps)
            }
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            _state.value = _state.value.copy(
                nerdStats = _state.value.nerdStats.copy(
                    audioCodec = format.sampleMimeType.orEmpty().substringAfter('/'),
                    audioChannels = format.channelCount,
                    audioSampleRateHz = format.sampleRate,
                ),
            )
        }

        // Asking the audio sink instead would crash: it may only be used on the playback thread
        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            val stats = _state.value.nerdStats
            _state.value = _state.value.copy(
                nerdStats = stats.copy(
                    audioDecoderName = CodecStatsResolver.audioDecoderLabel(audioTrackConfig.encoding, stats.audioDecoderName),
                    audioOutputChannels = Integer.bitCount(audioTrackConfig.channelConfig),
                    dolbyFullRange = DolbyRangeControl.lastResult.takeIf {
                        fullRangeAudio && "ac3" in stats.audioCodec && stats.audioDecoderName.startsWith("ffmpeg")
                    },
                ),
            )
            app.audioOutputs.refresh()
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long,
        ) {
            _state.value = _state.value.copy(
                nerdStats = _state.value.nerdStats.copy(
                    droppedFrames = _state.value.nerdStats.droppedFrames + droppedFrames,
                ),
            )
        }
    }

    private val mediaSession = PlayerMediaSession(
        app,
        player,
        object : MediaSession.Callback() {
            override fun onPlay() = player.play()
            override fun onPause() = player.pause()
            override fun onSeekTo(pos: Long) = seekTo(pos)
            override fun onFastForward() = stepSeek(+1)
            override fun onRewind() = stepSeek(-1)
            override fun onSkipToNext() = playNext()
            override fun onSkipToPrevious() = playPrevious()
            override fun onStop() {
                _state.value = _state.value.copy(finished = true)
            }
        },
    )

    fun setSystemControlsActive(active: Boolean) = mediaSession.setActive(active)

    init {
        applyDefaultTrackSelectionParameters(AppSettings())
        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)
        player.setVideoFrameMetadataListener(frameMetadataListener)
        // Settings and the phone page stay reachable while a video plays, and devices come and go
        audioSettingsJob = scope.launch {
            combine(app.settingsRepository.settingsFlow, app.audioOutputs.devices, ::Pair)
                .collect { (settings, devices) -> applyAudioSettings(settings, devices) }
        }
    }

    private fun applyDefaultTrackSelectionParameters(settings: AppSettings) {
        player.trackSelectionParameters = TrackSelectionPolicy.applyDefaults(
            builder = player.trackSelectionParameters.buildUpon(),
            audioSetting = settings.defaultAudioLanguage,
            subtitleSetting = settings.defaultSubtitleLanguage,
        ).build()
    }

    fun startQueue(queue: List<MediaItemWithDetails>, startIndex: Int, resume: Boolean, isPlaylist: Boolean) {
        if (queue.isEmpty()) return
        if (_state.value.currentItem != null && !released) {
            savePlaybackProgress(force = true)
        }
        val clamped = startIndex.coerceIn(0, queue.lastIndex)
        _state.value = _state.value.copy(
            queue = queue,
            currentIndex = clamped,
            isPlaylist = isPlaylist,
            finished = false,
            error = null,
        )
        scope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            app.audioOutputs.refresh()
            applyAudioSettings(settings, app.audioOutputs.devices.value)
            _state.value = _state.value.copy(
                ultrawideSubtitleShift = settings.ultrawideSubtitleShiftEnabled,
                aspectMode = AspectZoomMode.fromId(settings.defaultAspectModeId),
            )
            loadIndex(clamped, resume = resume)
            startPositionLoop()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        savePlaybackProgress(force = true)
        scope.launch {
            loadIndex(index, resume = true)
        }
    }

    private fun isVideoDecoderError(error: PlaybackException): Boolean =
        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED

    private fun maybeArmDvStallWatchdog() {
        if (!activeVideoIsDolbyVision || forceDvBaseLayer || firstVideoFrameRendered) return
        if (lastVideoDecoderName.isBlank() || dvStallWatchdogJob != null) return
        val fp = _state.value.currentItem?.item?.fingerprint ?: return
        if (dvFallbackAttemptedForFp == fp) return
        val idx = _state.value.currentIndex
        val decoderName = lastVideoDecoderName
        dvStallWatchdogJob = scope.launch(Dispatchers.Main) {
            delay(4_500L)
            if (!released &&
                !firstVideoFrameRendered &&
                !forceDvBaseLayer &&
                player.playWhenReady &&
                player.playbackState == Player.STATE_BUFFERING &&
                _state.value.currentItem?.item?.fingerprint == fp &&
                dvFallbackAttemptedForFp != fp
            ) {
                Log.w(
                    TAG,
                    "DV decoder ($decoderName) stalled with 0 frames after 4.5s; falling back to HDR10/SDR base layer",
                )
                triggerDvBaseLayerFallback(idx, fp)
            }
        }
    }

    private fun triggerDvBaseLayerFallback(index: Int, fingerprint: String) {
        dvStallWatchdogJob?.cancel()
        dvStallWatchdogJob = null
        dvFallbackAttemptedForFp = fingerprint
        forceDvBaseLayer = true
        val resumeAtMs = player.currentPosition.coerceAtLeast(0L)
        scope.launch(Dispatchers.Main) {
            loadIndex(
                index = index,
                resume = activeResumeFlag,
                preserveDvFallback = true,
                explicitStartPosMs = resumeAtMs,
            )
        }
    }

    private fun estimateBitrateKbps(entry: MediaItemWithDetails?): Int {
        if (entry == null) return 0
        val bytes = entry.item.fileSizeBytes
        val durMs = player.duration.takeIf { it > 1_000L } ?: entry.effectiveDurationMs
        if (bytes <= 0L || durMs <= 1_000L) return 0
        return ((bytes * 8.0) / (durMs / 1000.0) / 1000.0).toInt().coerceAtLeast(0)
    }

    private suspend fun loadIndex(
        index: Int,
        resume: Boolean,
        preserveDvFallback: Boolean = false,
        explicitStartPosMs: Long? = null,
    ) {
        val entry = _state.value.queue.getOrNull(index) ?: return
        activeResumeFlag = resume
        nextUpDismissedForIndex = -1
        restoredTracksForFp = null
        wolJob?.cancel()
        dvStallWatchdogJob?.cancel()
        dvStallWatchdogJob = null
        firstVideoFrameRendered = false
        activeVideoIsDolbyVision = false
        _cues.value = CueGroup.EMPTY_TIME_ZERO
        if (wolAttemptedForFp != entry.item.fingerprint) {
            wolAttemptedForFp = null
        }
        if (!preserveDvFallback) {
            forceDvBaseLayer = false
            if (dvFallbackAttemptedForFp != entry.item.fingerprint) {
                dvFallbackAttemptedForFp = null
            }
        }
        bufferHealthTracker.reset()
        additiveSeeker.reset()
        frameRateEstimator.reset()
        lastVideoFormat = null
        lastVideoDecoderName = ""
        containerFps = 0f
        afrAppliedForCurrentItem = false
        afrAppliedWithValidSurface = false
        lastAppliedAfrFps = 0f

        val savedState = app.database.playbackStateDao().getByFingerprint(entry.item.fingerprint)
        val showScope = TrackSelectionPolicy.showScopeKey(entry.item.showKey)
        val folderScope = TrackSelectionPolicy.folderScopeKey(entry.item.sourceId, entry.item.parentId)
        val showRule = showScope?.let { app.database.trackRuleOverrideDao().getByKey(it) }
        val folderRule = folderScope?.let { app.database.trackRuleOverrideDao().getByKey(it) }
        val settings = app.settingsRepository.settingsFlow.first()
        preferHdr10 = settings.preferHdr10

        val resolvedRule = TrackSelectionPolicy.resolveEffectiveRule(
            fileState = savedState,
            showRule = showRule,
            folderRule = folderRule,
            defaultAudioSetting = settings.defaultAudioLanguage,
            defaultSubtitleSetting = settings.defaultSubtitleLanguage,
        )
        player.trackSelectionParameters = TrackSelectionPolicy.applyResolvedDefaults(
            builder = player.trackSelectionParameters.buildUpon(),
            rule = resolvedRule,
        ).build()

        val startPosMs = explicitStartPosMs ?: if (resume && savedState != null && !savedState.watched && savedState.positionMs >= 15_000L) {
            savedState.positionMs
        } else {
            0L
        }

        val subOffset = resolvedRule.subtitleOffsetMs
        val audioOffset = resolvedRule.audioOffsetMs
        renderersFactory.setSubtitleOffsetMs(subOffset)
        audioDelayProcessor.setDelayMs(audioOffset)

        val storedSidecars = runCatching {
            json.decodeFromString<List<SubtitleResource>>(entry.item.sidecarSubtitlesJson)
        }.getOrDefault(emptyList())
        val liveSidecars = if (entry.item.sourceId.isNotBlank() && entry.item.parentId.isNotBlank()) {
            app.sourceRepository.discoverSidecarsForItem(entry.item)
        } else {
            emptyList()
        }
        val sidecars = (storedSidecars + liveSidecars).distinctBy { it.url }

        val subtitleConfigs = sidecars.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.mimeType)
                .setLanguage(sub.language.ifBlank { null })
                .setLabel(sub.label.ifBlank { "Sidecar (${sub.language.ifBlank { "ext" }})" })
                .setSelectionFlags(TrackSelectionPolicy.sidecarSelectionFlags(sub.label, sub.url))
                .build()
        }

        val mediaItem = MediaItem.Builder()
            .setMediaId(entry.item.fingerprint)
            .setUri(Uri.parse(entry.item.uri))
            .setMimeType(entry.item.container.takeIf { entry.item.isCast && it.isNotEmpty() })
            .setSubtitleConfigurations(subtitleConfigs)
            .build()

        _state.value = _state.value.copy(
            currentIndex = index,
            error = null,
            wakingStatus = null,
            isBuffering = true,
            videoWidth = 0,
            videoHeight = 0,
            pixelWidthHeightRatio = 1f,
            audioDelayMs = audioOffset,
            subtitleDelayMs = subOffset,
            nextUpCountdownSec = null,
            seekPreview = null,
            chapters = emptyList(),
            isHdrContent = entry.item.hdrFormat.isNotBlank(),
            activeTrackRuleScope = resolvedRule.activeScopeLabel,
            nerdStats = CodecNerdStats(
                hdrProfile = entry.item.hdrFormat,
                bitrateKbps = estimateBitrateKbps(entry),
            ),
        )

        // Position 0 of a live stream is its oldest moment; the default position is live
        player.setMediaItem(mediaItem, if (entry.item.isCast && startPosMs == 0L) C.TIME_UNSET else startPosMs)
        player.prepare()
        player.playWhenReady = true
    }

    private fun startPositionLoop() {
        positionLoopJob?.cancel()
        positionLoopJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(_state.value.currentItem?.effectiveDurationMs ?: 0L)
                val buf = player.bufferedPosition.coerceAtLeast(pos)
                val bufferedSec = ((buf - pos) / 1000L).coerceAtLeast(0L)

                var nextUpCountdown: Int? = null
                val next = _state.value.autoNextItem
                val settings = app.settingsRepository.settingsFlow.first()
                if (settings.nextUpEnabled && next != null && dur > 60_000L &&
                    nextUpDismissedForIndex != _state.value.currentIndex
                ) {
                    val remainingSec = ((dur - pos) / 1000L).toInt()
                    if (remainingSec in 1..25) {
                        nextUpCountdown = remainingSec
                    }
                }

                val health = bufferHealthTracker.sample()
                val measuredFps = frameRateEstimator.estimateFps()
                val fpsSettled = frameRateEstimator.sampleCount >= 12
                val currentFps = _state.value.nerdStats.fps
                val resolvedFps = when {
                    fpsSettled && measuredFps > 1f -> measuredFps
                    measuredFps > 1f && containerFps <= 0f -> measuredFps
                    else -> currentFps
                }
                if (resolvedFps > 1f &&
                    (!afrAppliedForCurrentItem || (fpsSettled && abs(resolvedFps - lastAppliedAfrFps) > 0.015f))
                ) {
                    applyAfrForFps(resolvedFps)
                }

                val updatedBitrate = _state.value.nerdStats.bitrateKbps.takeIf { it > 0 }
                    ?: estimateBitrateKbps(_state.value.currentItem)

                _state.value = _state.value.copy(
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = buf,
                    nextUpCountdownSec = nextUpCountdown,
                    nerdStats = _state.value.nerdStats.copy(
                        fps = resolvedFps,
                        bitrateKbps = updatedBitrate,
                        bufferedSeconds = bufferedSec,
                        currentMbps = health.currentMbps,
                        peakMbps = health.peakMbps,
                        throughputHistoryMbps = health.historyMbps,
                    ),
                )

                val now = SystemClock.elapsedRealtime()
                if (now - lastSavedEpochMs >= 10_000L && player.isPlaying) {
                    lastSavedEpochMs = now
                    savePlaybackProgress(force = false)
                }
                delay(500L)
            }
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun stepSeek(direction: Int) {
        val dur = player.duration.takeIf { it > 0L } ?: _state.value.currentItem?.effectiveDurationMs ?: 0L
        val cur = player.currentPosition.coerceAtLeast(0L)
        val preview = additiveSeeker.step(direction, cur, dur)
        _state.value = _state.value.copy(seekPreview = preview)

        seekCommitJob?.cancel()
        seekCommitJob = scope.launch(Dispatchers.Main) {
            delay(550L)
            val target = additiveSeeker.consumePendingTarget()
            if (target != null) {
                player.seekTo(target)
                _state.value = _state.value.copy(positionMs = target, seekPreview = null)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        additiveSeeker.reset()
        seekCommitJob?.cancel()
        val dur = player.duration.takeIf { it > 0L } ?: _state.value.currentItem?.effectiveDurationMs ?: 0L
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped, seekPreview = null)
    }

    fun selectAudioTrack(option: TrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        saveTrackSelection(audioTrackId = option.id, subtitleTrackId = null)
        saveScopeTrackRule(audioLanguage = option.language.takeIf { it != "und" })
    }

    fun selectSubtitleTrack(option: TrackOption?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            player.trackSelectionParameters = builder.build()
            _cues.value = CueGroup.EMPTY_TIME_ZERO
            saveTrackSelection(audioTrackId = null, subtitleTrackId = "OFF")
            saveScopeTrackRule(subtitlesDisabled = true)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            player.trackSelectionParameters = builder.build()
            saveTrackSelection(audioTrackId = null, subtitleTrackId = option.id)
            saveScopeTrackRule(
                subtitleLanguage = option.language.takeIf { it != "und" },
                subtitlesDisabled = false,
            )
        }
    }

    fun adjustAudioDelay(deltaMs: Long) {
        val next = (_state.value.audioDelayMs + deltaMs).coerceIn(-3_000L, 3_000L)
        audioDelayProcessor.setDelayMs(next)
        _state.value = _state.value.copy(audioDelayMs = next)
        savePlaybackProgress(force = true)
        saveScopeTrackRule(audioOffsetMs = next)
    }

    fun resetAudioDelay() {
        audioDelayProcessor.setDelayMs(0L)
        _state.value = _state.value.copy(audioDelayMs = 0L)
        savePlaybackProgress(force = true)
        saveScopeTrackRule(audioOffsetMs = 0L)
    }

    fun adjustSubtitleDelay(deltaMs: Long) {
        val next = (_state.value.subtitleDelayMs + deltaMs).coerceIn(-10_000L, 10_000L)
        renderersFactory.setSubtitleOffsetMs(next)
        _state.value = _state.value.copy(subtitleDelayMs = next)
        savePlaybackProgress(force = true)
        saveScopeTrackRule(subtitleOffsetMs = next)
    }

    fun resetSubtitleDelay() {
        renderersFactory.setSubtitleOffsetMs(0L)
        _state.value = _state.value.copy(subtitleDelayMs = 0L)
        savePlaybackProgress(force = true)
        saveScopeTrackRule(subtitleOffsetMs = 0L)
    }

    // These only store the setting; applyAudioSettings picks it up, as it does a change made in Settings
    fun toggleEarcPassthrough() {
        scope.launch { app.settingsRepository.setEarcPassthrough(!_state.value.earcPassthrough) }
    }

    fun toggleNightMode() {
        scope.launch { app.settingsRepository.setNightModeEnabled(!_state.value.nightModeEnabled) }
    }

    fun cycleAudioOption(option: AudioOption<*>) {
        val output = _state.value.audioOutput ?: return
        scope.launch { app.settingsRepository.updateAudioProfile(output.kind, option::next) }
    }

    fun toggleUltrawideSubtitleShift() {
        val newVal = !_state.value.ultrawideSubtitleShift
        _state.value = _state.value.copy(ultrawideSubtitleShift = newVal)
        scope.launch {
            app.settingsRepository.setUltrawideSubtitleShift(newVal)
        }
    }

    fun resetActiveTrackRule() {
        val item = _state.value.currentItem?.item ?: return
        scope.launch {
            TrackSelectionPolicy.showScopeKey(item.showKey)?.let {
                app.database.trackRuleOverrideDao().deleteByKey(it)
            }
            TrackSelectionPolicy.folderScopeKey(item.sourceId, item.parentId)?.let {
                app.database.trackRuleOverrideDao().deleteByKey(it)
            }
            app.database.playbackStateDao().getByFingerprint(item.fingerprint)?.let { existing ->
                app.database.playbackStateDao().upsert(
                    existing.copy(
                        selectedAudioTrackId = null,
                        selectedSubtitleTrackId = null,
                        subtitleOffsetMs = 0L,
                        audioOffsetMs = 0L,
                    ),
                )
            }
            val settings = app.settingsRepository.settingsFlow.first()
            applyDefaultTrackSelectionParameters(settings)
            renderersFactory.setSubtitleOffsetMs(0L)
            audioDelayProcessor.setDelayMs(0L)
            _state.value = _state.value.copy(
                audioDelayMs = 0L,
                subtitleDelayMs = 0L,
                activeTrackRuleScope = null,
            )
        }
    }

    fun cycleAspectMode() {
        val modes = AspectZoomMode.entries
        val next = modes[( _state.value.aspectMode.ordinal + 1) % modes.size]
        _state.value = _state.value.copy(aspectMode = next)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        player.playbackParameters = PlaybackParameters(clamped)
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    fun toggleNerdStats() {
        _state.value = _state.value.copy(showNerdStats = !_state.value.showNerdStats)
    }

    fun dismissNextUp() {
        nextUpDismissedForIndex = _state.value.currentIndex
        _state.value = _state.value.copy(nextUpCountdownSec = null)
    }

    fun playNextNow() {
        val nextIdx = _state.value.currentIndex + 1
        if (nextIdx in _state.value.queue.indices) {
            jumpToQueueIndex(nextIdx)
        }
    }

    fun playNext() {
        playNextNow()
    }

    fun playPrevious() {
        val idx = _state.value.currentIndex
        if (idx > 0) {
            jumpToQueueIndex(idx - 1)
        } else if (_state.value.queue.isNotEmpty()) {
            seekTo(0L)
        }
    }

    private fun markWatchedAndAdvance() {
        val snapshotState = _state.value
        val item = snapshotState.currentItem ?: return
        val currentIdx = snapshotState.currentIndex
        val dur = player.duration.coerceAtLeast(item.effectiveDurationMs)
        val audioTrackId = snapshotState.audioTracks.firstOrNull { it.selected }?.id
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val subTrackId = if (textDisabled) "OFF" else snapshotState.subtitleTracks.firstOrNull { it.selected }?.id
        val subDelay = snapshotState.subtitleDelayMs
        val audioDelay = snapshotState.audioDelayMs

        if (!item.item.isCast) persistScope.launch {
            val existing = app.database.playbackStateDao().getByFingerprint(item.item.fingerprint)
            app.database.playbackStateDao().upsert(
                PlaybackStateEntity(
                    fingerprint = item.item.fingerprint,
                    positionMs = dur,
                    durationMs = dur,
                    watched = true,
                    lastPlayedEpoch = System.currentTimeMillis(),
                    selectedAudioTrackId = audioTrackId ?: existing?.selectedAudioTrackId,
                    selectedSubtitleTrackId = subTrackId ?: existing?.selectedSubtitleTrackId,
                    subtitleOffsetMs = subDelay,
                    audioOffsetMs = audioDelay,
                ),
            )
        }
        scope.launch(Dispatchers.Main) {
            val nextUpEnabled = app.settingsRepository.settingsFlow.first().nextUpEnabled
            // Skipping or seeking back in the meantime wins
            if (released || _state.value.currentIndex != currentIdx || player.playbackState != Player.STATE_ENDED) return@launch
            if (nextUpEnabled && snapshotState.autoNextItem != null && nextUpDismissedForIndex != currentIdx) {
                loadIndex(currentIdx + 1, resume = false)
            } else {
                _state.value = _state.value.copy(finished = true)
            }
        }
    }

    fun savePlaybackProgress(force: Boolean) {
        val snapshotState = _state.value
        val item = snapshotState.currentItem ?: return
        if (item.item.isCast) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(item.effectiveDurationMs)
        if (!force && pos <= 0L) return

        val watched = dur > 0L && (pos.toDouble() / dur.toDouble()) > 0.92
        val effectivePos = if (pos < 15_000L && !watched) 0L else pos

        // Snapshot all player/UI fields synchronously on Main before player.release() or loadIndex() mutates them
        val fingerprint = item.item.fingerprint
        val selectedAudioId = snapshotState.audioTracks.firstOrNull { it.selected }?.id
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val selectedSubId = if (textDisabled) "OFF" else snapshotState.subtitleTracks.firstOrNull { it.selected }?.id
        val subDelay = snapshotState.subtitleDelayMs
        val audioDelay = snapshotState.audioDelayMs
        val now = System.currentTimeMillis()

        persistScope.launch {
            val existing = app.database.playbackStateDao().getByFingerprint(fingerprint)
            app.database.playbackStateDao().upsert(
                PlaybackStateEntity(
                    fingerprint = fingerprint,
                    positionMs = effectivePos,
                    durationMs = dur,
                    watched = watched || (existing?.watched == true && effectivePos == 0L),
                    lastPlayedEpoch = now,
                    selectedAudioTrackId = selectedAudioId ?: existing?.selectedAudioTrackId,
                    selectedSubtitleTrackId = selectedSubId ?: existing?.selectedSubtitleTrackId,
                    subtitleOffsetMs = subDelay,
                    audioOffsetMs = audioDelay,
                ),
            )
        }
    }

    private fun saveTrackSelection(audioTrackId: String?, subtitleTrackId: String?) {
        val item = _state.value.currentItem ?: return
        if (item.item.isCast) return
        scope.launch {
            val existing = app.database.playbackStateDao().getByFingerprint(item.item.fingerprint)
                ?: PlaybackStateEntity(fingerprint = item.item.fingerprint)
            app.database.playbackStateDao().upsert(
                existing.copy(
                    selectedAudioTrackId = audioTrackId ?: existing.selectedAudioTrackId,
                    selectedSubtitleTrackId = subtitleTrackId ?: existing.selectedSubtitleTrackId,
                    lastPlayedEpoch = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun findChapters(tracks: Tracks): List<ChapterMark> = chapterMarks(
        tracks.groups.flatMap { group -> (0 until group.length).mapNotNull { group.getTrackFormat(it).metadata } }
            .flatMap { metadata -> (0 until metadata.length()).map { metadata.get(it) } }
            .filterIsInstance<Chapter>(),
    )

    private fun updateTrackLists(tracks: Tracks) {
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()

        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                val selected = group.isTrackSelected(tIdx)
                val lang = fmt.language.orEmpty().ifBlank { "und" }
                val label = fmt.label?.takeIf { it.isNotBlank() } ?: Locale(lang).displayLanguage.ifBlank { lang }

                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val ch = when (fmt.channelCount) {
                            6 -> "5.1"
                            8 -> "7.1"
                            2 -> "2.0"
                            1 -> "1.0"
                            else -> if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        }
                        val codec = fmt.sampleMimeType.orEmpty().substringAfter('/').uppercase()
                        audio += TrackOption(
                            id = fmt.id ?: "a:$gIdx:$tIdx:$lang",
                            groupIndex = gIdx,
                            trackIndex = tIdx,
                            label = label,
                            language = lang,
                            codecInfo = listOf(codec, ch).filter { it.isNotBlank() }.joinToString(" "),
                            selected = selected,
                        )
                    }

                    C.TRACK_TYPE_TEXT -> {
                        val codec = fmt.sampleMimeType.orEmpty().substringAfter('/').uppercase()
                        subs += TrackOption(
                            id = fmt.id ?: "s:$gIdx:$tIdx:$lang",
                            groupIndex = gIdx,
                            trackIndex = tIdx,
                            label = label,
                            language = lang,
                            codecInfo = codec,
                            selected = selected,
                        )
                    }
                }
            }
        }

        _state.value = _state.value.copy(audioTracks = audio, subtitleTracks = subs, chapters = findChapters(tracks))
    }

    private fun applySavedTracksIfNeeded(tracks: Tracks) {
        if (tracks.groups.isEmpty()) return
        val item = _state.value.currentItem ?: return
        if (restoredTracksForFp == item.item.fingerprint) return
        restoredTracksForFp = item.item.fingerprint

        scope.launch {
            val saved = app.database.playbackStateDao().getByFingerprint(item.item.fingerprint) ?: return@launch
            val savedAudio = saved.selectedAudioTrackId
            val savedSub = saved.selectedSubtitleTrackId

            if (!savedAudio.isNullOrBlank()) {
                _state.value.audioTracks.firstOrNull { it.id == savedAudio }?.let { opt ->
                    val grp = tracks.groups.getOrNull(opt.groupIndex)
                    if (grp != null) {
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, opt.trackIndex))
                            .build()
                    }
                }
            }
            if (savedSub == "OFF") {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            } else if (!savedSub.isNullOrBlank()) {
                _state.value.subtitleTracks.firstOrNull { it.id == savedSub }?.let { opt ->
                    val grp = tracks.groups.getOrNull(opt.groupIndex)
                    if (grp != null) {
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, opt.trackIndex))
                            .build()
                    }
                }
            }
        }
    }

    private fun saveScopeTrackRule(
        audioLanguage: String? = null,
        subtitleLanguage: String? = null,
        subtitlesDisabled: Boolean? = null,
        subtitleOffsetMs: Long? = null,
        audioOffsetMs: Long? = null,
    ) {
        val item = _state.value.currentItem?.item ?: return
        val scopeKey = TrackSelectionPolicy.showScopeKey(item.showKey)
            ?: TrackSelectionPolicy.folderScopeKey(item.sourceId, item.parentId)
            ?: return
        val scopeLabel = if (scopeKey.startsWith("show:")) "Show Rule" else "Folder Rule"
        scope.launch {
            val existing = app.database.trackRuleOverrideDao().getByKey(scopeKey)
                ?: TrackRuleOverrideEntity(scopeKey = scopeKey)
            app.database.trackRuleOverrideDao().upsert(
                existing.copy(
                    audioLanguage = audioLanguage ?: existing.audioLanguage,
                    subtitleLanguage = when {
                        subtitlesDisabled == true -> null
                        subtitleLanguage != null -> subtitleLanguage
                        else -> existing.subtitleLanguage
                    },
                    subtitlesDisabled = subtitlesDisabled ?: existing.subtitlesDisabled,
                    subtitleOffsetMs = subtitleOffsetMs ?: existing.subtitleOffsetMs,
                    audioOffsetMs = audioOffsetMs ?: existing.audioOffsetMs,
                    updatedAtEpoch = System.currentTimeMillis(),
                ),
            )
            _state.value = _state.value.copy(activeTrackRuleScope = scopeLabel)
        }
    }

    /** Brings the player in line with the audio settings. Only what the decoder or the output depends on restarts the sound. */
    private fun applyAudioSettings(settings: AppSettings, devices: List<AudioOutput>) {
        if (released) return
        val output = devices.resolve(settings.audioOutput)
        val profile = settings.audioProfile(output.kind)
        val passthrough = settings.earcPassthroughEnabled && settings.audioOutput.allowsPassthrough
        val decoderChanged = earcEnabled != passthrough || fullRangeAudio != profile.fullRange
        earcEnabled = passthrough
        fullRangeAudio = profile.fullRange
        val channelsChanged = audioMixProcessor.update(MixSettings(profile, output.maxChannels, settings.nightModeEnabled))

        // Null leaves the choice to the TV
        val device = output.device.takeIf { output.kind == settings.audioOutput }
        if (device?.id != preferredDeviceId) {
            preferredDeviceId = device?.id
            player.setPreferredAudioDevice(device)
        }
        _state.value = _state.value.copy(
            earcPassthrough = earcEnabled,
            passthroughAllowed = settings.audioOutput.allowsPassthrough,
            nightModeEnabled = settings.nightModeEnabled,
            audioOutput = output,
            audioProfile = profile,
        )
        val playing = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        if (playing && (decoderChanged || channelsChanged)) {
            val position = player.currentPosition.coerceAtLeast(0L)
            player.stop()
            player.prepare()
            player.seekTo(position)
        }
    }

    private fun applyAfrForFps(fps: Float, explicitSurface: Surface? = null) {
        if (fps <= 1f) return
        afrAppliedForCurrentItem = true
        lastAppliedAfrFps = fps
        scope.launch(Dispatchers.Main) {
            val afrEnabled = app.settingsRepository.settingsFlow.first().autoFrameRateEnabled
            val surface = explicitSurface ?: findSurfaceView(rootViewProvider())?.holder?.surface
            if (surface != null && surface.isValid) {
                afrAppliedWithValidSurface = true
            }
            val status = afrController.applyFrameRate(activityProvider(), surface, fps, afrEnabled)
            _state.value = _state.value.copy(afrStatus = status)
        }
    }

    private fun reconcileVideoStats() {
        val format = lastVideoFormat ?: return
        val itemHdrHint = _state.value.currentItem?.item?.hdrFormat.orEmpty()
        val codec = CodecStatsResolver.resolveVideoCodec(format.sampleMimeType, lastVideoDecoderName)
        val hdr = CodecStatsResolver.resolveHdrProfile(
            formatMime = format.sampleMimeType,
            colorTransfer = format.colorInfo?.colorTransfer ?: Format.NO_VALUE,
            decoderName = lastVideoDecoderName,
            forceDvBaseLayer = forceDvBaseLayer,
            itemHdrHint = itemHdrHint,
        )
        val itemHdr = itemHdrHint.isNotBlank()
        _state.value = _state.value.copy(
            nerdStats = _state.value.nerdStats.copy(
                videoCodec = codec,
                hdrProfile = hdr,
            ),
            isHdrContent = hdr.isNotBlank() || itemHdr,
        )
    }

    private fun describeHdr(format: Format): String {
        return CodecStatsResolver.resolveHdrProfile(
            formatMime = format.sampleMimeType,
            colorTransfer = format.colorInfo?.colorTransfer ?: Format.NO_VALUE,
            decoderName = lastVideoDecoderName,
            forceDvBaseLayer = forceDvBaseLayer,
            itemHdrHint = _state.value.currentItem?.item?.hdrFormat.orEmpty(),
        )
    }

    private fun findSurfaceView(view: View?): SurfaceView? {
        if (view == null) return null
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findSurfaceView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    fun cancelWaking() {
        wolJob?.cancel()
        wolJob = null
        _state.value = _state.value.copy(wakingStatus = null, error = "Cancelled waking server")
    }

    fun release() {
        if (released) return
        released = true
        savePlaybackProgress(force = true)
        mediaSession.release()
        positionLoopJob?.cancel()
        seekCommitJob?.cancel()
        wolJob?.cancel()
        dvStallWatchdogJob?.cancel()
        audioSettingsJob?.cancel()
        afrController.restore(activityProvider())
        player.clearVideoFrameMetadataListener(frameMetadataListener)
        player.removeListener(playerListener)
        player.removeAnalyticsListener(analyticsListener)
        player.release()
    }

    private companion object {
        const val TAG = "HarborPlayer"
    }

    private class HybridDataSourceFactory(
        private val app: HarborApplication,
        private val bufferHealthTracker: BufferHealthTracker,
    ) : DataSource.Factory {
        private val okHttpFactory = OkHttpDataSource.Factory(app.okHttpClient)
        private val smbFactory = SmbDataSource.Factory(
            smbClientManager = app.smbClientManager,
            sourceLookup = { sourceId -> app.database.mediaSourceDao().getById(sourceId) },
            onNetworkBytesRead = { bytes -> bufferHealthTracker.recordBytes(bytes.toLong()) },
        )
        private val defaultFactory = DefaultDataSource.Factory(app)

        override fun createDataSource(): DataSource {
            return object : DataSource {
                private var delegate: DataSource? = null
                private val listeners = CopyOnWriteArrayList<TransferListener>()

                override fun addTransferListener(transferListener: TransferListener) {
                    listeners += transferListener
                    delegate?.addTransferListener(transferListener)
                }

                override fun open(dataSpec: DataSpec): Long {
                    val scheme = dataSpec.uri.scheme.orEmpty().lowercase()
                    val ds = when (scheme) {
                        "http", "https" -> okHttpFactory.createDataSource()
                        "smb" -> smbFactory.createDataSource()
                        else -> defaultFactory.createDataSource()
                    }
                    if (scheme != "smb") {
                        ds.addTransferListener(bufferHealthTracker)
                    }
                    listeners.forEach { ds.addTransferListener(it) }
                    delegate = ds
                    return ds.open(dataSpec)
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    delegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

                override fun getUri(): Uri? = delegate?.uri

                override fun getResponseHeaders(): Map<String, List<String>> =
                    delegate?.responseHeaders ?: emptyMap()

                override fun close() {
                    delegate?.close()
                    delegate = null
                }
            }
        }
    }
}
