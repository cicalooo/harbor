package com.harbor.tv.player

import com.harbor.tv.data.settings.AudioOutputProfile
import com.harbor.tv.data.settings.SpeakerLayout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

class ChannelMixerTest {
    private val standard = AudioOutputProfile()

    private fun out(input: Int, layout: SpeakerLayout, device: Int? = null) =
        outputChannels(input, MixSettings(AudioOutputProfile(layout), device))

    private fun db(ratio: Float) = 20f * log10(ratio)

    /** The loudest sample per output channel for a steady tone at [levels] per input channel. */
    private fun play(mixer: ChannelMixer, levels: FloatArray, outputs: Int, seconds: Float = 1f): FloatArray {
        val peaks = FloatArray(outputs)
        val mixed = FloatArray(outputs)
        val frames = (48_000 * seconds).toInt()
        for (n in 0 until frames) {
            val wave = sin(2 * PI * 1_000 * n / 48_000).toFloat()
            mixer.mix(FloatArray(levels.size) { levels[it] * wave }, mixed)
            // Leaves out the first half, while Night mode settles
            if (n > frames / 2) for (o in mixed.indices) peaks[o] = max(peaks[o], abs(mixed[o]))
        }
        return peaks
    }

    @Test
    fun automaticFoldsDownOnlyForDevicesThatTakeFewerChannels() {
        for (input in 3..8) assertEquals("$input", 2, out(input, SpeakerLayout.AUTO, device = 2))
        assertEquals(1, out(1, SpeakerLayout.AUTO, device = 2))
        assertEquals(6, out(8, SpeakerLayout.AUTO, device = 6))
        assertEquals(8, out(8, SpeakerLayout.AUTO, device = 8))
        assertEquals(6, out(6, SpeakerLayout.AUTO, device = null))
        assertEquals(6, out(6, SpeakerLayout.AS_IN_TRACK, device = 2))
        // Tracks with more channels than 7.1 are left alone
        assertEquals(12, out(12, SpeakerLayout.STEREO, device = 2))
    }

    @Test
    fun aChosenLayoutHoldsForEveryTrackFromMonoTo71() {
        for (input in 1..8) {
            assertEquals(1, out(input, SpeakerLayout.MONO))
            assertEquals(2, out(input, SpeakerLayout.STEREO))
            assertEquals(6, out(input, SpeakerLayout.SURROUND_5_1))
            assertEquals(8, out(input, SpeakerLayout.SURROUND_7_1))
        }
    }

    @Test
    fun noMixCanOverloadItsOutputBesidesTheBassChannel() {
        for (input in 1..8) for (output in listOf(1, 2, 6, 8)) for (fill in listOf(false, true)) {
            val profile = AudioOutputProfile(fillSpeakers = fill, dialogueDb = 6, surroundDb = 6)
            mixMatrix(input, output, profile).forEach { row ->
                val sum = row.filterIndexed { i, _ -> !(input in 6..8 && i == 3) }.sumOf { abs(it).toDouble() }
                assertTrue("$input to $output: $sum", sum <= 1.0001)
            }
        }
    }

    @Test
    fun everyMainChannelIsHeardOnEveryLayoutAndLeftMirrorsRight() {
        for (input in 1..8) for (output in listOf(1, 2, 6, 8)) {
            val matrix = mixMatrix(input, output, standard)
            for (i in 0 until input) assertTrue("$input to $output, channel $i", matrix.any { it[i] > 0f })
            assertEquals("$input to $output", matrix.first().sum(), matrix[if (output == 1) 0 else 1].sum(), 1e-5f)
        }
    }

    @Test
    fun matchingLayoutsAreLeftUntouched() {
        for (channels in listOf(1, 2, 3, 4, 5, 6, 8)) {
            val mixer = ChannelMixer(48_000, channels, channels, MixSettings())
            assertTrue("$channels", mixer.isTransparent)
        }
        assertFalse(ChannelMixer(48_000, 6, 2, MixSettings()).isTransparent)
        assertFalse(ChannelMixer(48_000, 6, 6, MixSettings(AudioOutputProfile(dialogueDb = 3))).isTransparent)
    }

    @Test
    fun surroundFoldsToStereoWithTheBroadcastBalance() {
        val (left, right) = mixMatrix(6, 2, standard)
        assertEquals(0f, left[1], 0f)
        assertEquals(0f, right[0], 0f)
        // Center, bass and surround sit 3 dB under the front speakers
        for (i in listOf(2, 3, 4)) assertEquals(-3f, db(left[i] / left[0]), 0.02f)
        assertEquals(0f, left[5], 0f)
        // Both pairs of a 7.1 track together carry the power of one
        val wide = mixMatrix(8, 2, standard)[0]
        assertEquals(0.5f, (wide[4] * wide[4] + wide[6] * wide[6]) / (wide[0] * wide[0]), 1e-4f)
    }

    @Test
    fun theSingleBackChannelOf61GoesToTheBackAndNotToOneSide() {
        val matrix = mixMatrix(7, 8, standard)
        assertEquals(matrix[4][4], matrix[5][4], 0f)
        assertTrue(matrix[4][4] > 0f)
        assertTrue(matrix[6][5] > 0f && matrix[6][6] == 0f)
        assertTrue(matrix[7][6] > 0f && matrix[7][5] == 0f)
    }

    @Test
    fun monoReachesBothEarsAndTheCenterSpeaker() {
        assertArrayEquals(floatArrayOf(1f, 1f), mixMatrix(1, 2, standard).map { it[0] }.toFloatArray(), 0f)
        val surround = mixMatrix(1, 6, standard).map { it[0] }
        assertEquals(listOf(0f, 0f, 1f, 0f, 0f, 0f), surround)
        val filled = mixMatrix(1, 6, AudioOutputProfile(fillSpeakers = true)).map { it[0] }
        assertTrue(filled.filterIndexed { i, _ -> i != 3 }.all { it > 0f })
        assertEquals(0f, filled[3], 0f)
    }

    @Test
    fun stereoStaysInFrontUnlessTheSpeakersAreFilled() {
        val plain = mixMatrix(2, 8, standard)
        assertTrue((2..7).all { plain[it].all { gain -> gain == 0f } })
        val filled = mixMatrix(2, 8, AudioOutputProfile(fillSpeakers = true))
        assertTrue(listOf(4, 6).all { filled[it][0] > 0f && filled[it][1] == 0f })
        assertTrue(listOf(5, 7).all { filled[it][1] > 0f && filled[it][0] == 0f })
        assertEquals(filled[2][0], filled[2][1], 0f)
    }

    @Test
    fun levelsMoveOnlyTheirOwnChannels() {
        val base = mixMatrix(6, 2, standard)[0]
        val louderVoice = mixMatrix(6, 2, AudioOutputProfile(dialogueDb = 6))[0]
        assertEquals(6f, db((louderVoice[2] / louderVoice[0]) / (base[2] / base[0])), 0.01f)
        assertEquals(base[4] / base[0], louderVoice[4] / louderVoice[0], 1e-5f)
        val moreBass = mixMatrix(6, 2, AudioOutputProfile(bassDb = 10))[0]
        assertEquals(10f, db(moreBass[3] / base[3]), 0.01f)
        assertEquals(base[0], moreBass[0], 0f)
        assertEquals(0f, mixMatrix(6, 2, AudioOutputProfile(bassDb = AudioOutputProfile.BASS_OFF))[0][3], 0f)
    }

    /** The reported symptom: with Night mode off, an explosion has to stay as far above speech as the track has it. */
    @Test
    fun withNightModeOffTheDistanceBetweenQuietAndLoudIsKept() {
        val speech = floatArrayOf(0f, 0f, 0.05f, 0f, 0f, 0f)
        val explosion = floatArrayOf(0.8f, 0.8f, 0.05f, 0f, 0.6f, 0.6f)
        fun range(settings: MixSettings): Float {
            val quiet = play(ChannelMixer(48_000, 6, 2, settings), speech, 2)[0]
            val loud = play(ChannelMixer(48_000, 6, 2, settings), explosion, 2)[0]
            return db(loud / quiet)
        }
        val inTrack = db((0.8f + 0.05f * 0.7071f + 0.6f * 0.7071f) / (0.05f * 0.7071f))
        assertEquals(inTrack, range(MixSettings()), 0.1f)
        assertTrue(range(MixSettings(nightMode = true)) < inTrack - 10f)
    }

    @Test
    fun nightModeKeepsTheBalanceBetweenChannels() {
        val levels = floatArrayOf(0.8f, 0.2f, 0.1f, 0f, 0.4f, 0.1f)
        val peaks = play(ChannelMixer(48_000, 6, 6, MixSettings(nightMode = true)), levels, 6)
        assertTrue(peaks[0] < 0.8f)
        for (i in listOf(1, 2, 4, 5)) assertEquals(levels[i] / levels[0], peaks[i] / peaks[0], 0.001f)
    }

    @Test
    fun turningNightModeOffDuringATrackStopsItCompletely() {
        val night = ChannelMixer(48_000, 2, 2, MixSettings(nightMode = true))
        val loud = floatArrayOf(0.9f, 0.9f)
        assertTrue(play(night, loud, 2)[0] < 0.7f)
        val day = ChannelMixer(48_000, 2, 2, MixSettings()).apply { continueFrom(night) }
        assertFalse(day.isTransparent)
        assertEquals(0.9f, play(day, loud, 2, seconds = 4f)[0], 0.001f)
        assertTrue(day.isTransparent)
    }

    @Test
    fun boostNeverClips() {
        val boosted = MixSettings(AudioOutputProfile(volumeDb = 9, bassDb = 10))
        val peaks = play(ChannelMixer(48_000, 6, 2, boosted), FloatArray(6) { 1f }, 2)
        assertTrue(peaks.all { it <= 0.99f })
        // Quiet scenes get the whole boost
        val quiet = FloatArray(6) { if (it == 2) 0.02f else 0f }
        val gain = play(ChannelMixer(48_000, 6, 2, MixSettings(AudioOutputProfile(volumeDb = 9))), quiet, 2)[0] /
            play(ChannelMixer(48_000, 6, 2, MixSettings()), quiet, 2)[0]
        assertEquals(9f, db(gain), 0.01f)
    }
}
