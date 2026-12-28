package com.harbor.tv.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputProfileTest {
    @Test
    fun everyOutputKeepsItsOwnMix() {
        val profiles = mapOf(
            AudioOutputKind.USB to AudioOutputProfile(SpeakerLayout.STEREO, dialogueDb = 3, fullRange = false),
            AudioOutputKind.OPTICAL to AudioOutputProfile(bassDb = 6),
        )
        assertEquals(profiles, decodeAudioProfiles(encodeAudioProfiles(profiles)))
        val settings = AppSettings(audioProfiles = profiles)
        assertEquals(6, settings.audioProfile(AudioOutputKind.OPTICAL).bassDb)
        assertEquals(AudioOutputProfile(), settings.audioProfile(AudioOutputKind.TV_SPEAKERS))
    }

    @Test
    fun unknownOrDamagedValuesFallBackToTheStandardMix() {
        assertTrue(decodeAudioProfiles(null).isEmpty())
        assertTrue(decodeAudioProfiles("{broken").isEmpty())
        // The first test app kept mixes by device name
        val stored = decodeAudioProfiles(
            """{"22:Some headset":{"bassDb":6},"USB":{"layout":"SURROUND_22_2","bassDb":3,"new":true}}""",
        )
        assertEquals(mapOf(AudioOutputKind.USB to AudioOutputProfile(bassDb = 3)), stored)
    }

    @Test
    fun onlyTheOfferedOutputsCanBeChosen() {
        assertEquals(AudioOutputKind.AUTO, AudioOutputKind.fromId(null))
        assertEquals(AudioOutputKind.AUTO, AudioOutputKind.fromId("22:Some headset"))
        assertEquals(AudioOutputKind.AUTO, AudioOutputKind.fromId("OTHER"))
        AudioOutputKind.CHOICES.forEach { assertEquals(it, AudioOutputKind.fromId(it.name)) }
    }

    @Test
    fun passthroughCountsOnlyWhereASoundbarMayBeConnected() {
        assertTrue(AudioOutputKind.AUTO.allowsPassthrough && AudioOutputKind.ARC.allowsPassthrough)
        for (output in listOf(AudioOutputKind.TV_SPEAKERS, AudioOutputKind.OPTICAL, AudioOutputKind.USB)) {
            assertFalse(output.name, output.allowsPassthrough)
        }
    }

    @Test
    fun pressingOkGoesThroughAllValuesAndBackToTheFirst() {
        (SOUND_LEVEL_OPTIONS + SPEAKER_LAYOUT_OPTION + SOUND_RANGE_OPTION).forEach { option ->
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
        assertEquals(0, SOUND_LEVEL_OPTIONS.first { it.title == "Dialogue Level" }.next(AudioOutputProfile(dialogueDb = 5)).dialogueDb)
    }

    @Test
    fun theLevelsRowCountsWhatWasChanged() {
        assertEquals("Standard", soundLevelsSummary(AudioOutputProfile(SpeakerLayout.STEREO, fullRange = false)))
        assertEquals("2 changed", soundLevelsSummary(AudioOutputProfile(dialogueDb = 3, fillSpeakers = true)))
    }
}
