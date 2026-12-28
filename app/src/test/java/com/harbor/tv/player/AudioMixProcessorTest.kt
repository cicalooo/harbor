package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import com.harbor.tv.data.settings.AudioOutputProfile
import com.harbor.tv.data.settings.SpeakerLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioMixProcessorTest {
    private val stereo = MixSettings(deviceChannels = 2)

    private fun AudioMixProcessor.start(channels: Int): AudioFormat =
        configure(AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT)).also { flush(StreamMetadata.DEFAULT) }

    private fun AudioMixProcessor.play(vararg samples: Int): List<Int> {
        val buffer = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { buffer.putShort(it.toShort()) }
        buffer.flip()
        queueInput(buffer)
        assertFalse(buffer.hasRemaining())
        val out = getOutput()
        return List(out.remaining() / 2) { out.getShort().toInt() }
    }

    @Test
    fun surroundComesOutAsStereoOnAStereoDevice() {
        val processor = AudioMixProcessor().apply { update(stereo) }
        assertEquals(2, processor.start(6).channelCount)
        // Two frames: left only, then center only
        val out = processor.play(10_000, 0, 0, 0, 0, 0, 0, 0, 10_000, 0, 0, 0)
        assertEquals(4, out.size)
        assertTrue(out[0] > 0 && out[1] == 0)
        assertTrue(out[2] > 0 && out[2] == out[3])
    }

    @Test
    fun stereoPassesThroughBitForBit() {
        val processor = AudioMixProcessor().apply { update(stereo) }
        assertEquals(2, processor.start(2).channelCount)
        val samples = intArrayOf(32_767, -32_768, 1, -1, 12_345, -54)
        assertEquals(samples.toList(), processor.play(*samples))
    }

    @Test
    fun onlyAChangeInTheNumberOfChannelsNeedsARestart() {
        val processor = AudioMixProcessor()
        assertFalse("nothing is playing", processor.update(stereo))
        processor.start(6)
        assertFalse(processor.update(stereo.copy(nightMode = true)))
        assertFalse(processor.update(stereo.copy(profile = AudioOutputProfile(dialogueDb = 6))))
        // Headphones unplugged: the next device takes 5.1
        assertTrue(processor.update(MixSettings(deviceChannels = 6)))
        assertTrue(processor.update(MixSettings(AudioOutputProfile(SpeakerLayout.MONO))))
        // Sound keeps coming in the old layout until the restart
        assertEquals(2, processor.play(1_000, 0, 0, 0, 0, 0).size)
        assertEquals(1, processor.start(6).channelCount)
        processor.reset()
        assertFalse(processor.update(MixSettings()))
    }

    @Test
    fun nightModeStopsDuringPlaybackWithoutARestart() {
        val processor = AudioMixProcessor().apply { update(stereo.copy(nightMode = true)) }
        processor.start(2)
        val loud = IntArray(48_000) { if (it / 2 % 48 < 24) 30_000 else -30_000 }
        assertTrue(processor.play(*loud).takeLast(1_000).max() < 25_000)
        processor.update(stereo)
        repeat(4) { processor.play(*loud) }
        assertEquals(loud.toList(), processor.play(*loud))
    }

    @Test
    fun tracksWithMoreThanEightChannelsAreLeftAlone() {
        val processor = AudioMixProcessor().apply { update(stereo) }
        assertEquals(AudioFormat.NOT_SET, processor.start(12))
        assertFalse(processor.isActive)
    }
}
