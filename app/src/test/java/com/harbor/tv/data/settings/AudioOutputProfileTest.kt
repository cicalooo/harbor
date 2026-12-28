package com.harbor.tv.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioOutputProfileTest {
    @Test
    fun everyDeviceKeepsItsOwnOptions() {
        val profiles = mapOf(
            "22:Nova" to AudioOutputProfile(SpeakerLayout.STEREO, dialogueDb = 3, fullRange = false),
            "6:Optical" to AudioOutputProfile(bassDb = 6),
        )
        assertEquals(profiles, decodeAudioProfiles(encodeAudioProfiles(profiles)))
        val settings = AppSettings(audioProfiles = profiles)
        assertEquals(6, settings.audioProfile("6:Optical").bassDb)
        assertEquals(AudioOutputProfile(), settings.audioProfile("2:TV"))
        assertEquals(AudioOutputProfile(), settings.audioProfile(null))
    }

    @Test
    fun unknownOrDamagedValuesFallBackToTheStandardMix() {
        assertEquals(emptyMap<String, AudioOutputProfile>(), decodeAudioProfiles(null))
        assertEquals(emptyMap<String, AudioOutputProfile>(), decodeAudioProfiles("{broken"))
        val later = decodeAudioProfiles("""{"a":{"layout":"SURROUND_22_2","bassDb":3,"new":true}}""")
        assertEquals(AudioOutputProfile(bassDb = 3), later["a"])
    }

    @Test
    fun pressingOkGoesThroughAllValuesAndBackToTheFirst() {
        AUDIO_OPTIONS.forEach { option ->
            var profile = AudioOutputProfile()
            val first = option.valueText(profile)
            val seen = mutableListOf<String>()
            do {
                seen += option.valueText(profile)
                profile = option.next(profile)
            } while (option.valueText(profile) != first && seen.size < 20)
            assertEquals(option.title, seen.distinct(), seen)
            assertEquals(option.title, AudioOutputProfile(), profile)
        }
        // A value from another version moves on to the first one
        assertEquals(0, AUDIO_OPTIONS.first { it.title == "Dialogue Level" }.next(AudioOutputProfile(dialogueDb = 5)).dialogueDb)
    }
}
