package com.harbor.tv.player

import com.harbor.tv.data.settings.AudioOutputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputsTest {
    private val speakers = AudioOutput(AudioOutputKind.TV_SPEAKERS, null, isDefault = true)
    private val usb = AudioOutput(AudioOutputKind.USB, 2, isDefault = false)
    private val bluetooth = AudioOutput(AudioOutputKind.OTHER, 2, isDefault = true)

    @Test
    fun automaticFollowsTheTv() {
        assertEquals(speakers, listOf(usb, speakers).resolve(AudioOutputKind.AUTO))
        assertEquals(bluetooth, listOf(bluetooth, usb).resolve(AudioOutputKind.AUTO))
        // A TV that lists nothing: tracks go out as they are
        val unknown = emptyList<AudioOutput>().resolve(AudioOutputKind.AUTO)
        assertEquals(AudioOutputKind.TV_SPEAKERS, unknown.kind)
        assertNull(unknown.maxChannels)
    }

    @Test
    fun aChosenOutputThatIsListedIsUsed() {
        assertEquals(usb, listOf(speakers, usb).resolve(AudioOutputKind.USB))
        // Of two, the one the TV plays through
        val second = usb.copy(isDefault = true)
        assertEquals(second, listOf(usb, second).resolve(AudioOutputKind.USB))
    }

    @Test
    fun opticalAndArcKeepTheirMixWhenTheTvDoesNotListThem() {
        val optical = listOf(speakers).resolve(AudioOutputKind.OPTICAL)
        assertEquals(AudioOutput(AudioOutputKind.OPTICAL, 2, isDefault = false), optical)
        assertEquals(2, outputChannels(8, MixSettings(deviceChannels = optical.maxChannels)))
        assertEquals(AudioOutputKind.ARC, listOf(speakers).resolve(AudioOutputKind.ARC).kind)
        assertEquals(AudioOutputKind.TV_SPEAKERS, listOf(bluetooth).resolve(AudioOutputKind.TV_SPEAKERS).kind)
    }

    @Test
    fun unpluggedUsbFollowsTheTvUntilItIsBack() {
        assertEquals(speakers, listOf(speakers).resolve(AudioOutputKind.USB))
        assertEquals("USB audio (not connected)", audioOutputText(AudioOutputKind.USB, speakers))
        assertEquals("USB audio", audioOutputText(AudioOutputKind.USB, usb))
        assertEquals("Automatic (TV speakers)", audioOutputText(AudioOutputKind.AUTO, speakers))
        val optical = listOf(speakers).resolve(AudioOutputKind.OPTICAL)
        assertEquals("Optical", audioOutputText(AudioOutputKind.OPTICAL, optical))
        assertTrue("TV's sound settings" in audioOutputHelp(AudioOutputKind.OPTICAL, optical))
    }

    @Test
    fun channelLimitsFollowTheConnection() {
        assertEquals(2, maxChannels(AudioOutputKind.OPTICAL, listOf(8)))
        assertEquals(2, maxChannels(AudioOutputKind.OTHER, emptyList()))
        assertEquals(2, maxChannels(AudioOutputKind.USB, emptyList()))
        assertEquals(8, maxChannels(AudioOutputKind.USB, listOf(2, 8)))
        assertEquals(6, maxChannels(AudioOutputKind.ARC, listOf(2, 6)))
        assertNull(maxChannels(AudioOutputKind.ARC, emptyList()))
        assertNull(maxChannels(AudioOutputKind.TV_SPEAKERS, listOf(2)))
    }
}
