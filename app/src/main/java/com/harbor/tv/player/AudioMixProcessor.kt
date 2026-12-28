package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Mixes decoded sound to the speakers of the current audio device, and applies Night mode. Doing both here, and not
 * with an Android audio effect, makes them work the same on every TV and stop at once when they are turned off.
 */
@UnstableApi
class AudioMixProcessor : BaseAudioProcessor() {

    @Volatile
    private var settings = MixSettings()

    @Volatile
    private var configuredInput = 0

    @Volatile
    private var configuredOutput = 0

    // Playback thread only
    private var mixer: ChannelMixer? = null
    private var mixerSettings: MixSettings? = null
    private var frame = FloatArray(0)
    private var mixed = FloatArray(0)

    /** Returns whether the sound has to restart, because the number of channels changes. The rest takes effect at once. */
    fun update(newSettings: MixSettings): Boolean {
        settings = newSettings
        return configuredInput != 0 && outputChannels(configuredInput, newSettings) != configuredOutput
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val input = inputAudioFormat.channelCount
        val pcm = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!pcm || input !in 1..8) {
            configuredInput = 0
            return AudioFormat.NOT_SET
        }
        val output = outputChannels(input, settings)
        configuredInput = input
        configuredOutput = output
        return AudioFormat(inputAudioFormat.sampleRate, output, inputAudioFormat.encoding)
    }

    override fun onFlush() {
        mixer = null
    }

    override fun onReset() {
        mixer = null
        configuredInput = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val input = inputAudioFormat.channelCount
        val output = outputAudioFormat.channelCount
        val current = currentMixer(input, output)
        val frames = inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        val out = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        if (current.isTransparent) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            repeat(frames) {
                for (i in 0 until input) frame[i] = inputBuffer.getFloat()
                current.mix(frame, mixed)
                for (o in 0 until output) out.putFloat(mixed[o])
            }
        } else {
            repeat(frames) {
                for (i in 0 until input) frame[i] = inputBuffer.getShort() / 32768f
                current.mix(frame, mixed)
                for (o in 0 until output) out.putShort((mixed[o] * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }

    private fun currentMixer(input: Int, output: Int): ChannelMixer {
        val wanted = settings
        val old = mixer
        if (old != null && wanted === mixerSettings) return old
        frame = FloatArray(input)
        mixed = FloatArray(output)
        return ChannelMixer(inputAudioFormat.sampleRate, input, output, wanted).also {
            if (old != null) it.continueFrom(old)
            mixer = it
            mixerSettings = wanted
        }
    }
}
