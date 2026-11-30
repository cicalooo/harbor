package com.harbor.tv.sources.usb

import androidx.media3.common.C
import com.harbor.tv.player.TrackSelectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbStorageBrowserSidecarTest {

    @Test
    fun matchingSidecarSubtitles_parsesForcedSdhRegionalAndPlainTracks() {
        val siblings = listOf(
            "Dune.Part.Two.2024.en.forced.srt" to "smb://nas/Dune.Part.Two.2024.en.forced.srt",
            "Dune.Part.Two.2024.eng.sdh.ass" to "smb://nas/Dune.Part.Two.2024.eng.sdh.ass",
            "Dune.Part.Two.2024.pt-BR.vtt" to "smb://nas/Dune.Part.Two.2024.pt-BR.vtt",
            "Dune.Part.Two.2024.srt" to "smb://nas/Dune.Part.Two.2024.srt",
            "Other.Movie.en.srt" to "smb://nas/Other.Movie.en.srt",
        )

        val matched = UsbStorageBrowser.matchingSidecarSubtitles(
            videoName = "Dune.Part.Two.2024.mkv",
            siblingFiles = siblings,
        )

        assertEquals(4, matched.size)

        val forced = matched[0]
        assertEquals("en", forced.language)
        assertEquals("application/x-subrip", forced.mimeType)
        assertTrue(forced.label.contains("Forced"))
        assertEquals(
            C.SELECTION_FLAG_FORCED,
            TrackSelectionPolicy.sidecarSelectionFlags(forced.label, forced.url),
        )

        val sdh = matched[1]
        assertEquals("eng", sdh.language)
        assertEquals("text/x-ssa", sdh.mimeType)
        assertTrue(sdh.label.contains("SDH"))

        val ptBr = matched[2]
        assertEquals("pt-br", ptBr.language)
        assertEquals("text/vtt", ptBr.mimeType)

        val plain = matched[3]
        assertEquals("", plain.language)
        assertEquals("Dune.Part.Two.2024.srt", plain.label)
    }

    @Test
    fun matchingSidecarSubtitles_subfolderModeCollectsAllWhenEnabled() {
        val subsFolderFiles = listOf(
            "English.srt" to "smb://nas/Subs/English.srt",
            "Japanese_Forced.ass" to "smb://nas/Subs/Japanese_Forced.ass",
        )
        val matched = UsbStorageBrowser.matchingSidecarSubtitles(
            videoName = "My.Movie.2024.mkv",
            siblingFiles = subsFolderFiles,
            matchAllInSubfolder = true,
        )
        assertEquals(2, matched.size)
        assertEquals("text/x-ssa", matched[1].mimeType)
        assertEquals(
            C.SELECTION_FLAG_FORCED,
            TrackSelectionPolicy.sidecarSelectionFlags(matched[1].label, matched[1].url),
        )
    }

    @Test
    fun resolveLocalPath_decodesPercentEncodedSpacesAndHandlesHyphenatedSidecars() {
        assertEquals(
            "/storage/1234-5678/TV Shows/Season 1",
            UsbStorageBrowser.resolveLocalPath("file:///storage/1234-5678/TV%20Shows/Season%201"),
        )
        assertEquals(
            "/storage/1234-5678/Movies",
            UsbStorageBrowser.resolveLocalPath("/storage/1234-5678/Movies"),
        )

        val matched = UsbStorageBrowser.matchingSidecarSubtitles(
            videoName = "Movie.2024.mkv",
            siblingFiles = listOf(
                "Movie.2024.en-sdh.srt" to "file:///tmp/Movie.2024.en-sdh.srt",
                "Movie.2024.eng-forced.srt" to "file:///tmp/Movie.2024.eng-forced.srt",
            ),
        )
        assertEquals(2, matched.size)
        assertEquals("en", matched[0].language)
        assertTrue(matched[0].label.contains("SDH"))
        assertEquals("eng", matched[1].language)
        assertTrue(matched[1].label.contains("Forced"))
    }
}
