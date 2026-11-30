package com.harbor.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoAspectCalculatorTest {

    @Test
    fun fitPreservesNoLetterboxWidescreenOn16By9() {
        // 1920x800 (2.40:1) on 960x540 (16:9) should NOT stretch height to 540
        val res = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 1920,
            videoHeight = 800,
            pixelWidthHeightRatio = 1f,
            aspectMode = AspectZoomMode.FIT,
        )
        assertEquals(960f, res.widthDp, 0.5f)
        assertEquals(400f, res.heightDp, 0.5f)
        assertEquals(2.4f, res.videoAspectRatio, 0.01f)
    }

    @Test
    fun fitMatches16By9ContentExactly() {
        val res = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 3840,
            videoHeight = 2160,
            pixelWidthHeightRatio = 1f,
            aspectMode = AspectZoomMode.FIT,
        )
        assertEquals(960f, res.widthDp, 0.5f)
        assertEquals(540f, res.heightDp, 0.5f)
    }

    @Test
    fun fitPillarboxesFourByThree() {
        val res = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 1440,
            videoHeight = 1080,
            pixelWidthHeightRatio = 1f,
            aspectMode = AspectZoomMode.FIT,
        )
        assertEquals(720f, res.widthDp, 0.5f)
        assertEquals(540f, res.heightDp, 0.5f)
    }

    @Test
    fun fitAccountsForAnamorphicPixelAspectRatio() {
        // 720x480 with SAR ~1.1852 => DAR ~1.778 (16:9)
        val res = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 720,
            videoHeight = 480,
            pixelWidthHeightRatio = 1.1852f,
            aspectMode = AspectZoomMode.FIT,
        )
        assertEquals(960f, res.widthDp, 0.5f)
        assertEquals(540f, res.heightDp, 0.5f)
    }

    @Test
    fun fillAndStretchModesBehaveAsExpected() {
        val fill = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 1920,
            videoHeight = 800,
            pixelWidthHeightRatio = 1f,
            aspectMode = AspectZoomMode.FILL,
        )
        assertEquals(1296f, fill.widthDp, 0.5f)
        assertEquals(540f, fill.heightDp, 0.5f)

        val stretch = VideoAspectCalculator.computeSurfaceSize(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            videoWidth = 1920,
            videoHeight = 800,
            pixelWidthHeightRatio = 1f,
            aspectMode = AspectZoomMode.STRETCH,
        )
        assertEquals(960f, stretch.widthDp, 0.5f)
        assertEquals(540f, stretch.heightDp, 0.5f)
    }

    @Test
    fun ultrawideLetterboxShiftPushesFrameToTopEdgeInFitMode() {
        val shift = VideoAspectCalculator.computeLetterboxShiftDp(
            containerWidthDp = 960f,
            containerHeightDp = 540f,
            surfaceHeightDp = 400f,
            videoAspectRatio = 2.4f,
            aspectMode = AspectZoomMode.FIT,
            shiftEnabled = true,
        )
        assertEquals(-70f, shift, 0.5f)

        assertEquals(
            0f,
            VideoAspectCalculator.computeLetterboxShiftDp(
                containerWidthDp = 960f,
                containerHeightDp = 540f,
                surfaceHeightDp = 400f,
                videoAspectRatio = 2.4f,
                aspectMode = AspectZoomMode.FIT,
                shiftEnabled = false,
            ),
            0.01f,
        )

        assertEquals(
            0f,
            VideoAspectCalculator.computeLetterboxShiftDp(
                containerWidthDp = 960f,
                containerHeightDp = 540f,
                surfaceHeightDp = 540f,
                videoAspectRatio = 1.778f,
                aspectMode = AspectZoomMode.FIT,
                shiftEnabled = true,
            ),
            0.01f,
        )

        assertEquals(
            0f,
            VideoAspectCalculator.computeLetterboxShiftDp(
                containerWidthDp = 960f,
                containerHeightDp = 540f,
                surfaceHeightDp = 400f,
                videoAspectRatio = 2.4f,
                aspectMode = AspectZoomMode.FILL,
                shiftEnabled = true,
            ),
            0.01f,
        )
    }
}
