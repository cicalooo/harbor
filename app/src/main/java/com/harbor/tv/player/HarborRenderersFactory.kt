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
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.renderer.OffsetRenderer
import java.util.concurrent.CopyOnWriteArrayList

@UnstableApi
class HarborRenderersFactory(
    context: Context,
    private val earcPassthroughProvider: () -> Boolean,
    val audioDelayProcessor: AudioDelayProcessor,
) : NextRenderersFactory(context) {

    private val textRenderers = CopyOnWriteArrayList<OffsetRenderer>()

    @Volatile
    private var currentSubtitleOffsetMs: Long = 0L

    @Volatile
    private var delegateAudioSink: DefaultAudioSink? = null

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

    fun supportsAudioPassthrough(format: Format): Boolean {
        if (!earcPassthroughProvider()) return false
        if (format.sampleMimeType == MimeTypes.AUDIO_RAW) return false
        return delegateAudioSink?.supportsFormat(format) == true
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
            .setAudioProcessors(arrayOf(audioDelayProcessor))
            .build()
        delegateAudioSink = defaultSink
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
        // passthrough is disabled or unsupported by the TV/soundbar.
        super.buildAudioRenderers(
            context,
            EXTENSION_RENDERER_MODE_ON,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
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
}
