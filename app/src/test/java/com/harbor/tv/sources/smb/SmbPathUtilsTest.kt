package com.harbor.tv.sources.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbPathUtilsTest {

    @Test
    fun validateSmbEntryName_acceptsCleanNamesAndRejectsInvalidCharacters() {
        assertEquals("Movie.2024.4K.mkv", SmbClientManager.validateSmbEntryName("  Movie.2024.4K.mkv  ").getOrNull())
        assertEquals("The Terror (2018)", SmbClientManager.validateSmbEntryName("The Terror (2018)").getOrNull())

        listOf("", "   ", ".", "..", "a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b").forEach { bad ->
            assertTrue("Expected failure for '$bad'", SmbClientManager.validateSmbEntryName(bad).isFailure)
        }
    }

    @Test
    fun buildSiblingRelativePath_handlesRootAndNestedEntries() {
        assertEquals("NewMovie.mkv", SmbClientManager.buildSiblingRelativePath("OldMovie.mkv", "NewMovie.mkv"))
        assertEquals(
            "Movies/Sci-Fi/Arrival (2016).mkv",
            SmbClientManager.buildSiblingRelativePath("Movies/Sci-Fi/Arrival.mkv", "Arrival (2016).mkv"),
        )
    }

    @Test
    fun rewritePrefixPath_rewritesTargetFolderAndChildrenOnly() {
        assertEquals(
            "TV/The Terror (2018)",
            SmbClientManager.rewritePrefixPath("TV/The.Terror", "TV/The.Terror", "TV/The Terror (2018)"),
        )
        assertEquals(
            "TV/The Terror (2018)/Season 01/S01E01.mkv",
            SmbClientManager.rewritePrefixPath("TV/The.Terror/Season 01/S01E01.mkv", "TV/The.Terror", "TV/The Terror (2018)"),
        )
        assertEquals(
            "TV/The.Terror.Extras/clip.mkv",
            SmbClientManager.rewritePrefixPath("TV/The.Terror.Extras/clip.mkv", "TV/The.Terror", "TV/The Terror (2018)"),
        )
    }

    @Test
    fun smbUriRoundTrip_preservesHashedAndSlashContainingSourceIds() {
        val hashedId = "smb:192.168.1.10:nas:a1b2c3d4e5f6"
        val uri1 = SmbClientManager.buildSmbUri(hashedId, "Media/Movies/4K/Film.mkv")
        assertEquals(hashedId to "Media/Movies/4K/Film.mkv", SmbClientManager.parseSmbUri(uri1))

        val legacyNestedId = "smb:192.168.1.10:nas:media/movies/4k"
        val uri2 = SmbClientManager.buildSmbUri(legacyNestedId, "Media/Movies/4K/Film.mkv")
        assertEquals(legacyNestedId to "Media/Movies/4K/Film.mkv", SmbClientManager.parseSmbUri(uri2))
    }
}
