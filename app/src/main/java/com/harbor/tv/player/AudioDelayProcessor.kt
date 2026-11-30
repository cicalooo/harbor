package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Thread-safe live PCM audio sync processor supporting +/- ms delay adjustments during local decode.
 * Supports 16-bit, 24-bit, 32-bit, and float PCM streams without mutating active playback state
 * during [onConfigure] or introducing cross-thread races between UI updates and ExoPlayer's audio thread.
 */
@UnstableApi
class AudioDelayProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetDelayMs: Long = 0L

    // Audio-thread-only counter of currently applied delay in PCM frames
    private var appliedDelayFrames: Long = 0L

    fun setDelayMs(delayMs: Long) {
        targetDelayMs = delayMs.coerceIn(-3_000L, 3_000L)
    }

    fun getDelayMs(): Long = targetDelayMs

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT,
            -> inputAudioFormat
            else -> AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        appliedDelayFrames = 0L
    }

    override fun onReset() {
        appliedDelayFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val sampleRate = inputAudioFormat.sampleRate
        val bytesPerFrame = inputAudioFormat.bytesPerFrame
        if (sampleRate <= 0 || bytesPerFrame <= 0) return

        val desiredFrames = (targetDelayMs * sampleRate.toLong()) / 1000L
        val deltaFrames = desiredFrames - appliedDelayFrames

        // Positive delta: emit bounded zero-filled silence chunk to delay audio
        if (deltaFrames > 0L) {
            val silenceFrames = minOf(deltaFrames, (sampleRate / 10).coerceAtLeast(1).toLong())
            val silenceBytes = (silenceFrames * bytesPerFrame).toInt()
            val out = replaceOutputBuffer(silenceBytes)
            out.position(0)
            var remainingZero = silenceBytes
            while (remainingZero > 0) {
                val chunk = minOf(remainingZero, ZERO_CHUNK.size)
                out.put(ZERO_CHUNK, 0, chunk)
                remainingZero -= chunk
            }
            out.flip()
            appliedDelayFrames += silenceFrames
            return
        }

        if (!inputBuffer.hasRemaining()) return

        // Negative delta: drop input frames to advance audio
        if (deltaFrames < 0L) {
            val availFrames = (inputBuffer.remaining() / bytesPerFrame).toLong()
            val toDrop = minOf(-deltaFrames, availFrames)
            if (toDrop > 0L) {
                inputBuffer.position(inputBuffer.position() + (toDrop * bytesPerFrame).toInt())
                appliedDelayFrames -= toDrop
            }
            if (!inputBuffer.hasRemaining()) return
        }

        val remaining = inputBuffer.remaining()
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    private companion object {
        val ZERO_CHUNK = ByteArray(4096)
    }
}
