package com.harbor.tv.webconfig

import com.harbor.tv.data.db.PlaylistEntryEntity
import com.harbor.tv.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebConfigApiTest {
    private fun order(vararg ids: String) = ids.mapIndexed { i, id -> PlaylistEntryEntity("p", id, i) }
    private fun List<PlaylistEntryEntity>.ids() = sortedBy { it.sortOrder }.map { it.fingerprint }

    @Test
    fun moveEntry_stepsOverHiddenEntriesAndKeepsThem() {
        val entries = order("a", "missing", "b", "c")
        val visible = setOf("a", "b", "c")
        assertEquals(listOf("b", "missing", "a", "c"), moveEntry(entries, visible, "a", 1).ids())
        assertEquals(listOf("a", "missing", "c", "b"), moveEntry(entries, visible, "c", -1).ids())
        assertEquals(entries, moveEntry(entries, visible, "a", -1))
        assertEquals(entries, moveEntry(entries, visible, "c", 1))
        assertEquals(entries, moveEntry(entries, visible, "gone", 1))
    }

    @Test
    fun everySettingShowsAValueAndCanBeFoundByItsTitle() {
        WEB_SETTINGS.forEach { (group, rows) ->
            assertEquals(group, rows.size, rows.map { it.title }.distinct().size)
            rows.forEach { row ->
                val value = row.read(AppSettings())
                assertTrue("$group/${row.title}: $value", value in 0..(row.options.lastIndex.takeIf { it >= 0 } ?: 1))
                assertEquals("$group/${row.title}", row.options.size, row.options.distinct().size)
            }
        }
        // A size set by an older version still shows the closest choice, as on the TV
        val size = WEB_SETTINGS.getValue("Subtitles").first { it.title == "Size" }
        assertEquals("24 sp", size.options[size.read(AppSettings(subtitleFontSizeSp = 23.4f))])
    }
}
