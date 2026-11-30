package com.harbor.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourcesFocusMemoryTest {

    @Test
    fun folderKey_isScopedBySourceAndFolder() {
        assertEquals("upnp:123::0/movies", SourcesFocusMemory.folderKey("upnp:123", "0/movies"))
    }

    @Test
    fun recordAndResolve_restoresLastOpenedChild() {
        var mem = emptyMap<String, String>()
        mem = SourcesFocusMemory.recordChild(mem, "smb:nas", "", "TV")
        mem = SourcesFocusMemory.recordChild(mem, "smb:nas", "TV", "Dark Matter")

        assertEquals(
            "TV",
            SourcesFocusMemory.resolveRestoreChildId(null, mem, "smb:nas", ""),
        )
        assertEquals(
            "Dark Matter",
            SourcesFocusMemory.resolveRestoreChildId(null, mem, "smb:nas", "TV"),
        )
        assertEquals(
            "ExplicitChild",
            SourcesFocusMemory.resolveRestoreChildId("ExplicitChild", mem, "smb:nas", "TV"),
        )
        assertNull(
            SourcesFocusMemory.resolveRestoreChildId(null, mem, "smb:nas", "Movies"),
        )
    }
}
