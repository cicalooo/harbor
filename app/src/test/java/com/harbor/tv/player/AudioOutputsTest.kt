package com.harbor.tv.player

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioOutputsTest {
    private val speakers = AudioOutput("2:TV", "TV speakers", null, isDefault = true)
    private val headphones = AudioOutput("22:Nova", "USB: Nova", 2, isDefault = false)

    @Test
    fun theChosenDevicePlaysWhileItIsConnected() {
        assertEquals(headphones, listOf(speakers, headphones).playing(headphones.key))
        assertEquals(speakers, listOf(speakers).playing(headphones.key))
        assertEquals(speakers, listOf(speakers, headphones).playing(""))
        assertNull(emptyList<AudioOutput>().playing(""))
    }

    @Test
    fun channelLimitsFollowTheConnection() {
        assertEquals(2, maxChannels(AudioDeviceInfo.TYPE_LINE_DIGITAL, listOf(8)))
        assertEquals(2, maxChannels(AudioDeviceInfo.TYPE_USB_HEADSET, emptyList()))
        assertEquals(8, maxChannels(AudioDeviceInfo.TYPE_USB_DEVICE, listOf(2, 8)))
        assertEquals(6, maxChannels(AudioDeviceInfo.TYPE_HDMI_ARC, listOf(2, 6)))
        assertNull(maxChannels(AudioDeviceInfo.TYPE_HDMI, emptyList()))
        assertNull(maxChannels(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, listOf(2)))
    }

    @Test
    fun labelsNameTheConnectionAndOnlyExternalDevices() {
        assertEquals("USB: Arctis Nova 7X", deviceLabel(AudioDeviceInfo.TYPE_USB_HEADSET, "USB-Audio - Arctis Nova 7X"))
        assertEquals("Optical", deviceLabel(AudioDeviceInfo.TYPE_LINE_DIGITAL, "C8K"))
        assertEquals("TV speakers", deviceLabel(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "C8K"))
    }
}
