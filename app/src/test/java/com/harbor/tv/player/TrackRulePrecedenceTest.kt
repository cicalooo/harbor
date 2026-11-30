package com.harbor.tv.player

import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.TrackRuleOverrideEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackRulePrecedenceTest {

    @Test
    fun resolveEffectiveRule_prefersShowOverFolderOverGlobal() {
        val folderRule = TrackRuleOverrideEntity(
            scopeKey = "folder:smb1:Anime",
            audioLanguage = "ja",
            subtitleLanguage = "en",
            subtitlesDisabled = false,
            subtitleOffsetMs = 200L,
            audioOffsetMs = -50L,
        )
        val showRule = TrackRuleOverrideEntity(
            scopeKey = "show:attack-on-titan",
            audioLanguage = "en",
            subtitleLanguage = null,
            subtitlesDisabled = true,
            subtitleOffsetMs = -100L,
            audioOffsetMs = 100L,
        )

        val resolved = TrackSelectionPolicy.resolveEffectiveRule(
            fileState = null,
            showRule = showRule,
            folderRule = folderRule,
            defaultAudioSetting = "auto",
            defaultSubtitleSetting = "auto",
        )

        assertEquals("en", resolved.audioLanguage)
        assertNull(resolved.subtitleLanguage)
        assertTrue(resolved.subtitlesDisabled)
        assertEquals(-100L, resolved.subtitleOffsetMs)
        assertEquals(100L, resolved.audioOffsetMs)
        assertEquals("Show Rule", resolved.activeScopeLabel)
    }

    @Test
    fun resolveEffectiveRule_usesFolderRuleWhenNoShowRule() {
        val folderRule = TrackRuleOverrideEntity(
            scopeKey = "folder:smb1:Anime",
            audioLanguage = "ja",
            subtitleLanguage = "en",
            subtitlesDisabled = false,
            subtitleOffsetMs = 300L,
        )

        val resolved = TrackSelectionPolicy.resolveEffectiveRule(
            fileState = null,
            showRule = null,
            folderRule = folderRule,
            defaultAudioSetting = "auto",
            defaultSubtitleSetting = "auto",
        )

        assertEquals("ja", resolved.audioLanguage)
        assertEquals("en", resolved.subtitleLanguage)
        assertFalse(resolved.subtitlesDisabled)
        assertEquals(300L, resolved.subtitleOffsetMs)
        assertEquals("Folder Rule", resolved.activeScopeLabel)
    }

    @Test
    fun resolveEffectiveRule_fileStateOverridesScopeOffsetsAndDisableFlag() {
        val showRule = TrackRuleOverrideEntity(
            scopeKey = "show:test-show",
            audioLanguage = "ja",
            subtitleLanguage = "en",
            subtitlesDisabled = false,
            subtitleOffsetMs = 100L,
            audioOffsetMs = 50L,
        )
        val fileState = PlaybackStateEntity(
            fingerprint = "fp-1",
            selectedSubtitleTrackId = "OFF",
            subtitleOffsetMs = 450L,
            audioOffsetMs = -150L,
        )

        val resolved = TrackSelectionPolicy.resolveEffectiveRule(
            fileState = fileState,
            showRule = showRule,
            folderRule = null,
            defaultAudioSetting = "auto",
            defaultSubtitleSetting = "auto",
        )

        assertEquals("ja", resolved.audioLanguage)
        assertNull(resolved.subtitleLanguage)
        assertTrue(resolved.subtitlesDisabled)
        assertEquals(450L, resolved.subtitleOffsetMs)
        assertEquals(-150L, resolved.audioOffsetMs)
    }

    @Test
    fun scopeKeyBuilders_ignoreBlankKeys() {
        assertNull(TrackSelectionPolicy.showScopeKey(""))
        assertNull(TrackSelectionPolicy.showScopeKey("   "))
        assertEquals("show:andor", TrackSelectionPolicy.showScopeKey("andor"))
        assertNull(TrackSelectionPolicy.folderScopeKey("", "Movies"))
        assertEquals("folder:smb1:Movies/4K", TrackSelectionPolicy.folderScopeKey("smb1", "Movies/4K"))
    }
}
