package com.harbor.tv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.text.TextOutput
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FullRangeDolbyRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.renderer.OffsetRenderer
import java.util.concurrent.CopyOnWriteArrayList

@UnstableApi
class HarborRenderersFactory(
    context: Context,
    private val earcPassthroughProvider: () -> Boolean,
    private val fullRangeProvider: () -> Boolean,
    private val audioMixProcessor: AudioMixProcessor,
    val audioDelayProcessor: AudioDelayProcessor,
) : NextRenderersFactory(context) {

    private val textRenderers = CopyOnWriteArrayList<OffsetRenderer>()

    @Volatile
    private var currentSubtitleOffsetMs: Long = 0L

    init {
        setDecoderManager(
            DecoderManager(
                DecoderMode.HARDWARE,
                DecoderMode.AUTO,
            ),
        )
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
    }

    fun setSubtitleOffsetMs(offsetMs: Long) {
        currentSubtitleOffsetMs = offsetMs
        for (renderer in textRenderers) {
            renderer.syncOffsetMilliseconds = offsetMs
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        // DefaultAudioSink.Builder(context) dynamically registers HDMI/eARC AudioCapabilitiesReceiver.
        // ForwardingAudioSink dynamically gates compressed bitstream passthrough based on earcPassthroughProvider().
        val defaultSink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(audioMixProcessor, audioDelayProcessor))
            .build()
        return object : ForwardingAudioSink(defaultSink) {
            override fun supportsFormat(format: Format): Boolean {
                if (!earcPassthroughProvider() && format.sampleMimeType != MimeTypes.AUDIO_RAW) {
                    return false
                }
                return super.supportsFormat(format)
            }

            override fun getFormatSupport(format: Format): Int {
                if (!earcPassthroughProvider() && format.sampleMimeType != MimeTypes.AUDIO_RAW) {
                    return AudioSink.SINK_FORMAT_UNSUPPORTED
                }
                return super.getFormatSupport(format)
            }
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        // Always keep EXTENSION_RENDERER_MODE_ON so MediaCodecAudioRenderer handles live eARC bitstream
        // passthrough when enabled, while NextLib's FfmpegAudioRenderer handles local PCM decoding whenever
        // passthrough is disabled or unsupported by the TV/soundbar. For full range, the TV's own Dolby and DTS decoders
        // are hidden: they compress and fold down in ways Harbor can't see. Passthrough doesn't ask for a decoder.
        val selector = MediaCodecSelector { mimeType, secure, tunneling ->
            if (fullRangeProvider() && mimeType in FULL_RANGE_TYPES && FfmpegLibrary.supportsFormat(mimeType)) {
                emptyList()
            } else {
                mediaCodecSelector.getDecoderInfos(mimeType, secure, tunneling)
            }
        }
        super.buildAudioRenderers(
            context,
            EXTENSION_RENDERER_MODE_ON,
            selector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        // Before NextLib's own FFmpeg renderer: the first of two equals gets the track
        val index = out.indexOfFirst { it is FfmpegAudioRenderer }.takeIf { it >= 0 } ?: out.size
        out.add(index, FullRangeDolbyRenderer(eventHandler, eventListener, audioSink) { fullRangeProvider() })
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        textRenderers.clear()
        val startIdx = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (i in startIdx until out.size) {
            val r = out[i]
            if (r is OffsetRenderer) {
                r.syncOffsetMilliseconds = currentSubtitleOffsetMs
                textRenderers += r
            }
        }
    }

    private companion object {
        val FULL_RANGE_TYPES = setOf(
            MimeTypes.AUDIO_AC3,
            MimeTypes.AUDIO_E_AC3,
            MimeTypes.AUDIO_E_AC3_JOC,
            MimeTypes.AUDIO_TRUEHD,
            MimeTypes.AUDIO_DTS,
            MimeTypes.AUDIO_DTS_HD,
        )
    }
}
