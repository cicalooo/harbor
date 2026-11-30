package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSelectionPolicyTest {

    @Test
    fun normalizePreferredLanguage_handlesAutoAndBlank() {
        assertNull(TrackSelectionPolicy.normalizePreferredLanguage(null))
        assertNull(TrackSelectionPolicy.normalizePreferredLanguage(""))
        assertNull(TrackSelectionPolicy.normalizePreferredLanguage("  "))
        assertNull(TrackSelectionPolicy.normalizePreferredLanguage("auto"))
        assertNull(TrackSelectionPolicy.normalizePreferredLanguage("AUTO"))
        assertEquals("en", TrackSelectionPolicy.normalizePreferredLanguage(" EN "))
        assertEquals("ja", TrackSelectionPolicy.normalizePreferredLanguage("ja"))
    }

    @Test
    fun applyDefaults_autoConfiguresContainerAudioAndForcedOnlySubtitles() {
        val params = TrackSelectionPolicy.applyDefaults(
            builder = TrackSelectionParameters.Builder()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setPreferredAudioLanguage("ja")
                .setPreferredTextLanguage("en")
                .setSelectUndeterminedTextLanguage(true),
            audioSetting = "auto",
            subtitleSetting = "auto",
        ).build()

        assertTrue(params.preferredAudioLanguages.isEmpty())
        assertTrue(params.preferredTextLanguages.isEmpty())
        assertFalse(params.selectUndeterminedTextLanguage)
        assertEquals(C.SELECTION_FLAG_DEFAULT, params.ignoredTextSelectionFlags)
        assertFalse(params.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertFalse(params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertTrue(params.overrides.isEmpty())
    }

    @Test
    fun applyDefaults_explicitSubtitleLanguageClearsIgnoredDefaultFlag() {
        val params = TrackSelectionPolicy.applyDefaults(
            builder = TrackSelectionParameters.Builder(),
            audioSetting = "en",
            subtitleSetting = "en",
        ).build()

        assertEquals(listOf("en"), params.preferredAudioLanguages)
        assertEquals(listOf("en"), params.preferredTextLanguages)
        assertFalse(params.selectUndeterminedTextLanguage)
        assertEquals(0, params.ignoredTextSelectionFlags)
    }

    @Test
    fun sidecarSelectionFlags_marksOnlyForcedSubtitles() {
        assertEquals(
            C.SELECTION_FLAG_FORCED,
            TrackSelectionPolicy.sidecarSelectionFlags("English Forced", "http://nas/Movie.en.srt"),
        )
        assertEquals(
            C.SELECTION_FLAG_FORCED,
            TrackSelectionPolicy.sidecarSelectionFlags("English", "http://nas/Movie.en.forced.srt"),
        )
        assertEquals(
            0,
            TrackSelectionPolicy.sidecarSelectionFlags("English", "http://nas/Movie.en.srt"),
        )
        assertEquals(
            0,
            TrackSelectionPolicy.sidecarSelectionFlags("Sidecar (ext)", "http://nas/sub.vtt"),
        )
    }
}
