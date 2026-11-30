package com.harbor.tv.player

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.Window
import java.util.Locale
import kotlin.math.abs

data class AfrStatus(
    val active: Boolean = false,
    val contentFps: Float = 0f,
    val displayHz: Float = 0f,
    val modeLabel: String = "",
)

data class DisplayModeCandidate(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

class AutoFrameRateController {
    private var savedModeId: Int? = null
    private var lastSurface: Surface? = null

    fun applyFrameRate(
        activity: Activity?,
        surface: Surface?,
        frameRate: Float,
        enabled: Boolean,
    ): AfrStatus {
        if (!enabled || frameRate <= 1f || activity == null) {
            return AfrStatus(active = false, contentFps = frameRate)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface != null && surface.isValid) {
            lastSurface = surface
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    surface.setFrameRate(
                        frameRate,
                        Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                        Surface.CHANGE_FRAME_RATE_ALWAYS,
                    )
                } else {
                    surface.setFrameRate(
                        frameRate,
                        Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    )
                }
            }
        }

        val display = currentDisplay(activity) ?: return AfrStatus(active = false, contentFps = frameRate)
        val currentMode = display.mode
        if (savedModeId == null) {
            savedModeId = currentMode.modeId
        }

        val sameResModes = display.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }.ifEmpty { display.supportedModes.toList() }

        val candidates = sameResModes.map {
            DisplayModeCandidate(
                modeId = it.modeId,
                width = it.physicalWidth,
                height = it.physicalHeight,
                refreshRate = it.refreshRate,
            )
        }
        val bestCandidate = selectBestCandidate(
            candidates = candidates,
            currentModeId = currentMode.modeId,
            contentFps = frameRate,
        )
        val bestMode = sameResModes.firstOrNull { it.modeId == bestCandidate?.modeId } ?: currentMode
        if (bestMode.modeId != currentMode.modeId) {
            applyPreferredMode(activity.window, bestMode.modeId)
        }

        return AfrStatus(
            active = true,
            contentFps = frameRate,
            displayHz = bestMode.refreshRate,
            modeLabel = "${bestMode.physicalWidth}x${bestMode.physicalHeight}@${String.format(Locale.US, "%.2f", bestMode.refreshRate)}Hz",
        )
    }

    fun restore(activity: Activity?, surface: Surface? = lastSurface) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface != null && surface.isValid) {
            runCatching {
                surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        }
        lastSurface = null
        val id = savedModeId ?: return
        savedModeId = null
        if (activity != null) {
            applyPreferredMode(activity.window, id)
        }
    }

    private fun applyPreferredMode(window: Window, modeId: Int) {
        val lp = window.attributes
        if (lp.preferredDisplayModeId != modeId) {
            lp.preferredDisplayModeId = modeId
            window.attributes = lp
        }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplay(activity: Activity): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            activity.windowManager.defaultDisplay
        }
    }

    companion object {
        /**
         * Selects the best display refresh-rate candidate for [contentFps].
         *
         * Rules:
         * 1. Never selects a mode slower than [contentFps] (e.g. never picks 24 Hz for 25 fps PAL).
         * 2. Prefers exact integer multiples (1x, 2x, 3x, 4x, 5x) within tight fractional tolerance
         *    (`<= 0.015 * m`, e.g. 23.976 -> 23.976 or 119.88 over 24.000).
         * 3. Next prefers near integer multiples (`<= 0.15 * m`, e.g. 23.976 -> 24.000 or 120.000).
         * 4. If no clean multiple exists (e.g. 25 fps on a 24Hz/60Hz panel), stays on the highest
         *    standard >= 60 Hz mode (or current mode if already >= 59 Hz) to avoid frame dropping.
         */
        fun selectBestCandidate(
            candidates: List<DisplayModeCandidate>,
            currentModeId: Int,
            contentFps: Float,
        ): DisplayModeCandidate? {
            if (candidates.isEmpty() || contentFps <= 1f) return null
            val valid = candidates.filter { it.refreshRate >= contentFps - 0.1f }
            if (valid.isEmpty()) {
                return candidates.maxByOrNull { it.refreshRate }
            }

            var bestExact: Pair<DisplayModeCandidate, Float>? = null
            var bestNear: Pair<DisplayModeCandidate, Float>? = null

            for (mode in valid) {
                val hz = mode.refreshRate
                for (mult in 1..5) {
                    val target = contentFps * mult
                    val diff = abs(hz - target)
                    val perFrameErr = diff / mult
                    if (perFrameErr <= 0.015f) {
                        // Exact cadence match (e.g. 23.976 -> 23.976 or 119.88)
                        val score = perFrameErr * 100f + (mult - 1) * 0.25f
                        if (bestExact == null || score < bestExact.second) {
                            bestExact = mode to score
                        }
                    } else if (perFrameErr <= 0.15f) {
                        // Near cadence match (e.g. 23.976 -> 24.00 or 120.00)
                        val score = perFrameErr * 100f + (mult - 1) * 0.25f
                        if (bestNear == null || score < bestNear.second) {
                            bestNear = mode to score
                        }
                    }
                }
            }

            bestExact?.first?.let { return it }
            bestNear?.first?.let { return it }

            // No clean multiple (e.g. 25fps on a 24Hz/60Hz panel): prefer current mode if >= 59 Hz,
            // else pick the highest >= 59 Hz mode so we never drop frames at 24 Hz.
            val current = valid.firstOrNull { it.modeId == currentModeId }
            if (current != null && current.refreshRate >= 59f) return current
            return valid.filter { it.refreshRate >= 59f }.maxByOrNull { it.refreshRate }
                ?: current
                ?: valid.maxByOrNull { it.refreshRate }
        }
    }
}
