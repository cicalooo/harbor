package com.harbor.tv.player

import kotlin.math.abs

data class SeekPreview(
    val targetPositionMs: Long,
    val totalDeltaMs: Long,
    val lastStepMs: Long,
    val stepLabel: String,
)

/**
 * Kodi-style additive step seeker:
 * rapid taps within [resetWindowMs] escalate step sizes (+10s -> +30s -> +1m -> +3m -> +5m)
 * and accumulate onto the pending seek target.
 */
class AdditiveSeekController(
    private val resetWindowMs: Long = 1_500L,
) {
    companion object {
        val STEP_DURATIONS_MS = longArrayOf(
            10_000L,
            30_000L,
            60_000L,
            180_000L,
            300_000L,
        )

        fun formatStepLabel(stepMs: Long, direction: Int): String {
            val sign = if (direction >= 0) "+" else "-"
            val sec = abs(stepMs) / 1000L
            return if (sec >= 60L) "${sign}${sec / 60L}m" else "${sign}${sec}s"
        }

        fun formatDeltaLabel(totalDeltaMs: Long): String {
            val sign = if (totalDeltaMs >= 0) "+" else "-"
            val absSec = abs(totalDeltaMs) / 1000L
            val mins = absSec / 60L
            val secs = absSec % 60L
            return when {
                mins > 0L && secs > 0L -> "$sign${mins}m ${secs}s"
                mins > 0L -> "$sign${mins}m"
                else -> "$sign${secs}s"
            }
        }
    }

    private var active: Boolean = false
    private var basePositionMs: Long = 0L
    private var pendingTargetMs: Long = 0L
    private var lastTapEpochMs: Long = 0L
    private var lastDirection: Int = 0
    private var stepIndex: Int = -1

    fun isActive(): Boolean = active

    fun step(
        direction: Int,
        currentPositionMs: Long,
        durationMs: Long,
        nowMs: Long = System.nanoTime() / 1_000_000L,
    ): SeekPreview {
        val dir = if (direction >= 0) 1 else -1
        val expired = !active || (nowMs - lastTapEpochMs > resetWindowMs)

        if (expired) {
            active = true
            basePositionMs = currentPositionMs
            pendingTargetMs = currentPositionMs
            stepIndex = 0
            lastDirection = dir
        } else if (dir != lastDirection) {
            // Reversing direction resets step size back to 10s from the current pending target
            stepIndex = 0
            lastDirection = dir
        } else {
            stepIndex = (stepIndex + 1).coerceAtMost(STEP_DURATIONS_MS.lastIndex)
        }

        lastTapEpochMs = nowMs
        val stepMs = STEP_DURATIONS_MS[stepIndex]
        val maxPos = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        pendingTargetMs = (pendingTargetMs + dir * stepMs).coerceIn(0L, maxPos)

        return SeekPreview(
            targetPositionMs = pendingTargetMs,
            totalDeltaMs = pendingTargetMs - basePositionMs,
            lastStepMs = stepMs * dir,
            stepLabel = formatStepLabel(stepMs, dir),
        )
    }

    fun consumePendingTarget(): Long? {
        if (!active) return null
        val target = pendingTargetMs
        reset()
        return target
    }

    fun reset() {
        active = false
        basePositionMs = 0L
        pendingTargetMs = 0L
        lastTapEpochMs = 0L
        lastDirection = 0
        stepIndex = -1
    }
}
