package com.harbor.tv.metadata

import com.harbor.tv.data.db.MetadataEntity
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbScraperLogicTest {

    @Test
    fun mergePreservedFields_keepsCustomLockedTitlesAcrossRescrape() {
        val existing = MetadataEntity(
            fingerprint = "fp-1",
            tmdbId = 100,
            tmdbMediaType = "movie",
            title = "Wrong Scraped Title",
            customTitle = "The Terror (Custom)",
            customEpisodeTitle = "",
            isTitleLocked = true,
            userRating = 8.5f,
        )
        val freshSameId = MetadataEntity(
            fingerprint = "fp-1",
            tmdbId = 100,
            tmdbMediaType = "movie",
            title = "Updated Scraped Title",
            rating = 7.9f,
        )

        val merged = TmdbScraper.mergePreservedFields(freshSameId, existing)
        assertTrue(merged.isTitleLocked)
        assertEquals("The Terror (Custom)", merged.customTitle)
        assertEquals("Updated Scraped Title", merged.title)
        assertEquals(8.5f, merged.userRating)
    }

    @Test
    fun mergePreservedFields_clearsUserRatingWhenMatchedToDifferentTmdbId() {
        val existing = MetadataEntity(
            fingerprint = "fp-2",
            tmdbId = 200,
            tmdbMediaType = "tv",
            tmdbShowId = 9001,
            title = "The Terror: Infamy",
            customTitle = "The Terror",
            customEpisodeTitle = "Custom Pilot",
            isTitleLocked = true,
            userRating = 6.0f,
            showUserRating = 7.0f,
        )
        val freshDifferentShow = MetadataEntity(
            fingerprint = "fp-2",
            tmdbId = 300,
            tmdbMediaType = "tv",
            tmdbShowId = 9002,
            title = "The Terror",
            rating = 8.1f,
            showRating = 8.0f,
        )

        val merged = TmdbScraper.mergePreservedFields(freshDifferentShow, existing)
        assertTrue(merged.isTitleLocked)
        assertEquals("The Terror", merged.customTitle)
        assertEquals("Custom Pilot", merged.customEpisodeTitle)
        assertNull(merged.userRating)
        assertNull(merged.showUserRating)
    }

    @Test
    fun mergePreservedFields_unlockedTitleUpdatesNormally() {
        val existing = MetadataEntity(
            fingerprint = "fp-3",
            tmdbId = 55,
            tmdbMediaType = "movie",
            title = "Old Title",
            isTitleLocked = false,
        )
        val fresh = MetadataEntity(
            fingerprint = "fp-3",
            tmdbId = 55,
            tmdbMediaType = "movie",
            title = "New Title",
        )

        val merged = TmdbScraper.mergePreservedFields(fresh, existing)
        assertFalse(merged.isTitleLocked)
        assertEquals("", merged.customTitle)
        assertEquals("New Title", merged.title)
    }

    @Test
    fun parseAccountStateRating_handlesPolymorphicRatedField() {
        assertNull(TmdbScraper.parseAccountStateRating(null))
        assertNull(TmdbScraper.parseAccountStateRating(JsonNull))
        assertNull(TmdbScraper.parseAccountStateRating(JsonPrimitive(false)))
        val ratedObj = buildJsonObject { put("value", 8.5) }
        assertEquals(8.5f, TmdbScraper.parseAccountStateRating(ratedObj))
    }

    @Test
    fun normalizeTmdbRating_snapsHalfStepsAndClampsRange() {
        assertEquals(8.5f, TmdbScraper.normalizeTmdbRating(8.3f))
        assertEquals(8.0f, TmdbScraper.normalizeTmdbRating(8.2f))
        assertEquals(0.5f, TmdbScraper.normalizeTmdbRating(0.0f))
        assertEquals(0.5f, TmdbScraper.normalizeTmdbRating(-3.0f))
        assertEquals(10.0f, TmdbScraper.normalizeTmdbRating(12.0f))
    }
}
