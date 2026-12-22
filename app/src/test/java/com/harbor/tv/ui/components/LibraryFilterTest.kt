package com.harbor.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFilterTest {
    private fun LibraryFilter.shows(year: Int? = 2014, resolution: String = "", hdr: String = "") =
        matches(isWatched = false, genres = emptySet(), itemYear = year, resolution = resolution, hdrFormat = hdr)

    @Test
    fun decadeAndPictureFilters() {
        val tens = LibraryFilter(decade = 2010)
        assertTrue(tens.shows(2010) && tens.shows(2019))
        assertFalse(tens.shows(2009) || tens.shows(2020) || tens.shows(null))

        val uhd = LibraryFilter(only4k = true)
        assertTrue(uhd.shows(resolution = "4K") && uhd.shows(resolution = "3840x2160"))
        assertFalse(uhd.shows(resolution = "1080p") || uhd.shows())

        val both = LibraryFilter(only4k = true, onlyHdr = true)
        assertTrue(both.shows(resolution = "4K", hdr = "HDR10"))
        assertFalse(both.shows(resolution = "4K") || both.shows(hdr = "HDR10"))
        assertEquals("3  ·  2010s  ·  4K  ·  HDR", both.copy(decade = 2010).describe(3))
    }
}
