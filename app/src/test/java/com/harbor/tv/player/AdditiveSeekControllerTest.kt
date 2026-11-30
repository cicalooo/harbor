package com.harbor.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AdditiveSeekControllerTest {

    @Test
    fun rapidTapsEscalateThroughKodiStepsAndAccumulate() {
        val seeker = AdditiveSeekController(resetWindowMs = 1500L)
        val duration = 7_200_000L // 2 hours
        val base = 600_000L // 10:00

        // Tap 1: +10s
        val p1 = seeker.step(+1, base, duration, nowMs = 1000L)
        assertEquals(10_000L, p1.totalDeltaMs)
        assertEquals("+10s", p1.stepLabel)

        // Tap 2: +30s -> total +40s
        val p2 = seeker.step(+1, base, duration, nowMs = 1300L)
        assertEquals(40_000L, p2.totalDeltaMs)
        assertEquals("+30s", p2.stepLabel)

        // Tap 3: +1m -> total +1m 40s
        val p3 = seeker.step(+1, base, duration, nowMs = 1600L)
        assertEquals(100_000L, p3.totalDeltaMs)
        assertEquals("+1m", p3.stepLabel)

        // Tap 4: +3m -> total +4m 40s
        val p4 = seeker.step(+1, base, duration, nowMs = 1900L)
        assertEquals(280_000L, p4.totalDeltaMs)
        assertEquals("+3m", p4.stepLabel)

        // Tap 5: +5m -> total +9m 40s
        val p5 = seeker.step(+1, base, duration, nowMs = 2200L)
        assertEquals(580_000L, p5.totalDeltaMs)
        assertEquals("+5m", p5.stepLabel)

        // Tap 6: stays capped at +5m
        val p6 = seeker.step(+1, base, duration, nowMs = 2500L)
        assertEquals(880_000L, p6.totalDeltaMs)
        assertEquals("+5m", p6.stepLabel)

        assertEquals(base + 880_000L, seeker.consumePendingTarget())
    }

    @Test
    fun resetsStepSizeAfterTimeoutOrDirectionReversal() {
        val seeker = AdditiveSeekController(resetWindowMs = 1500L)
        seeker.step(+1, 100_000L, 1_000_000L, nowMs = 1000L) // +10s -> 110s
        val rev = seeker.step(-1, 100_000L, 1_000_000L, nowMs = 1200L) // -10s -> 100s
        assertEquals(0L, rev.totalDeltaMs)
        assertEquals("-10s", rev.stepLabel)

        // After > 1500ms gap, resets back to +10s from new position
        val fresh = seeker.step(+1, 300_000L, 1_000_000L, nowMs = 5000L)
        assertEquals(310_000L, fresh.targetPositionMs)
        assertEquals(10_000L, fresh.totalDeltaMs)
    }
}
