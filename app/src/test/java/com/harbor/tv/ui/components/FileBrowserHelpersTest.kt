package com.harbor.tv.ui.components

import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Test

class FileBrowserHelpersTest {

    @Test
    fun fileBrowserViewMode_parsesNewAndLegacyViewModeIds() {
        assertEquals(FileBrowserViewMode.LIST, FileBrowserViewMode.fromId(FileBrowserViewMode.LIST.id))
        assertEquals(FileBrowserViewMode.DETAILS, FileBrowserViewMode.fromId(FileBrowserViewMode.DETAILS.id))
        assertEquals(FileBrowserViewMode.TILES, FileBrowserViewMode.fromId(FileBrowserViewMode.TILES.id))
        assertEquals(FileBrowserViewMode.LIST, FileBrowserViewMode.fromId(ViewMode.DETAILED_LIST.id))
        assertEquals(FileBrowserViewMode.TILES, FileBrowserViewMode.fromId(ViewMode.WIDE_GRID.id))
        assertEquals(FileBrowserViewMode.LIST, FileBrowserViewMode.fromId(null))
    }

    @Test
    fun formatFileSize_formatsBytesKbMbGbCleanly() {
        assertEquals("", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("2 KB", formatFileSize(2_048L))
        assertEquals("680 MB", formatFileSize(680L * 1024L * 1024L))
        assertEquals("14.2 GB", formatFileSize((14.2 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }
}
