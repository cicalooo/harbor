package com.harbor.tv.player

import kotlin.math.abs

data class SurfaceDimensions(
    val widthDp: Float,
    val heightDp: Float,
    val videoAspectRatio: Float,
)

/**
 * Computes the target SurfaceView size assuming a 16:9 default TV display when container
 * dimensions match standard widescreen panels. Preserves exact Display Aspect Ratio (DAR) in FIT
 * mode so no-letterbox widescreen files (e.g. 2.39:1 3840x1600 / 1920x800) are letterboxed rather
 * than vertically stretched across 16:9.
 */
object VideoAspectCalculator {
    private const val DEFAULT_DISPLAY_ASPECT = 16f / 9f

    fun computeSurfaceSize(
        containerWidthDp: Float,
        containerHeightDp: Float,
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float,
        aspectMode: AspectZoomMode,
    ): SurfaceDimensions {
        val safeW = containerWidthDp.coerceAtLeast(1f)
        val safeH = containerHeightDp.coerceAtLeast(1f)
        val displayAspect = if (containerWidthDp > 0f && containerHeightDp > 0f) {
            safeW / safeH
        } else {
            DEFAULT_DISPLAY_ASPECT
        }

        val sar = pixelWidthHeightRatio.takeIf { it > 0.1f && !it.isNaN() } ?: 1f
        val dar = if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() * sar) / videoHeight.toFloat()
        } else {
            DEFAULT_DISPLAY_ASPECT
        }

        val isApproxScreenAspect = abs(dar - displayAspect) / displayAspect < 0.015f

        val fitSize: Pair<Float, Float> = when {
            isApproxScreenAspect -> safeW to safeH
            dar > displayAspect -> safeW to (safeW / dar)
            else -> (safeH * dar) to safeH
        }

        val (outW, outH) = when (aspectMode) {
            AspectZoomMode.FIT -> fitSize
            AspectZoomMode.FILL -> when {
                isApproxScreenAspect -> (safeW * 1.33f) to (safeH * 1.33f)
                dar > displayAspect -> (safeH * dar) to safeH
                else -> safeW to (safeW / dar)
            }
            AspectZoomMode.STRETCH -> safeW to safeH
            AspectZoomMode.ORIGINAL -> (fitSize.first * 0.90f) to (fitSize.second * 0.90f)
        }

        return SurfaceDimensions(
            widthDp = outW,
            heightDp = outH,
            videoAspectRatio = dar,
        )
    }

    /**
     * Computes vertical layout offset in dp to push ultrawide (2.39:1 / 2.35:1) frames flush
     * to the top edge in FIT mode so captions sit cleanly inside the enlarged bottom black bar.
     */
    fun computeLetterboxShiftDp(
        containerWidthDp: Float,
        containerHeightDp: Float,
        surfaceHeightDp: Float,
        videoAspectRatio: Float,
        aspectMode: AspectZoomMode,
        shiftEnabled: Boolean,
    ): Float {
        if (!shiftEnabled || aspectMode != AspectZoomMode.FIT) return 0f
        if (videoAspectRatio < 1.95f || containerWidthDp <= 0f) return 0f
        val barTotal = containerHeightDp - surfaceHeightDp
        if (barTotal < 24f) return 0f
        return -(barTotal / 2f)
    }
}
