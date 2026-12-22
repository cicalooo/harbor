package com.harbor.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CrashLogTest {
    @Test
    fun reportLeadsWithTheUnderlyingCause() {
        val error = RuntimeException("Playback failed", IllegalStateException("No decoder"))
        val lines = crashReport("Harbor 1.0", LocalDateTime.of(2026, 1, 2, 3, 4), "main", error).lines()

        assertEquals("2026-01-02 03:04, Harbor 1.0", lines[0])
        assertEquals("java.lang.IllegalStateException: No decoder", lines[1])
        assertTrue(lines.any { it.startsWith("java.lang.RuntimeException: Playback failed") })
        assertTrue(lines.any { "CrashLogTest" in it })
    }
}
