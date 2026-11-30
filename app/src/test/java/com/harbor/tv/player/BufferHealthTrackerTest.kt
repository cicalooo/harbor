package com.harbor.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferHealthTrackerTest {

    @Test
    fun sample_computesAccurateMbpsAndResets() {
        val tracker = BufferHealthTracker()
        // Baseline call establishes window start
        val initSnap = tracker.sample(nowMs = 1_000L)
        assertTrue(initSnap.historyMbps.isEmpty())

        // 1,250,000 bytes in 500 ms == 10,000,000 bits / 0.5 s == 20.0 Mbps
        tracker.recordBytes(1_250_000L)
        val snap1 = tracker.sample(nowMs = 1_500L)
        assertEquals(20.0f, snap1.currentMbps, 0.05f)
        assertEquals(20.0f, snap1.peakMbps, 0.05f)
        assertEquals(1, snap1.historyMbps.size)

        // Second window with 625,000 bytes in 500 ms == 10.0 Mbps (peak remains 20.0)
        tracker.recordBytes(625_000L)
        val snap2 = tracker.sample(nowMs = 2_000L)
        assertEquals(10.0f, snap2.currentMbps, 0.05f)
        assertEquals(20.0f, snap2.peakMbps, 0.05f)
        assertEquals(2, snap2.historyMbps.size)

        tracker.reset()
        val afterReset = tracker.sample(nowMs = 3_000L)
        assertTrue(afterReset.historyMbps.isEmpty())
    }

    @Test
    fun sample_capsHistoryAtFortySamples() {
        val tracker = BufferHealthTracker()
        var t = 1_000L
        tracker.sample(nowMs = t)
        repeat(55) { i ->
            t += 500L
            tracker.recordBytes(((i + 1) * 100_000L))
            tracker.sample(nowMs = t)
        }
        val finalSnap = tracker.sample(nowMs = t + 500L)
        assertEquals(BufferHealthTracker.MAX_SAMPLES, finalSnap.historyMbps.size)
    }
}
