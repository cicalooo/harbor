package com.harbor.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoFrameRateControllerTest {

    @Test
    fun pal25fpsOn24And60HzPanel_selects60HzInsteadOf24Hz() {
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, width = 3840, height = 2160, refreshRate = 24.0f),
            DisplayModeCandidate(modeId = 2, width = 3840, height = 2160, refreshRate = 23.976f),
            DisplayModeCandidate(modeId = 3, width = 3840, height = 2160, refreshRate = 60.0f),
        )
        val picked = AutoFrameRateController.selectBestCandidate(
            candidates = modes,
            currentModeId = 3,
            contentFps = 25.0f,
        )
        assertEquals(3, picked?.modeId)
    }

    @Test
    fun cinema23976_prefersExactFractionalMatchOverInteger24Hz() {
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, width = 3840, height = 2160, refreshRate = 24.0f),
            DisplayModeCandidate(modeId = 2, width = 3840, height = 2160, refreshRate = 23.976f),
            DisplayModeCandidate(modeId = 3, width = 3840, height = 2160, refreshRate = 60.0f),
            DisplayModeCandidate(modeId = 4, width = 3840, height = 2160, refreshRate = 119.88f),
        )
        val picked = AutoFrameRateController.selectBestCandidate(
            candidates = modes,
            currentModeId = 3,
            contentFps = 23.976f,
        )
        assertEquals(2, picked?.modeId)
    }

    @Test
    fun pal25fpsWith50HzSupport_selects50Hz() {
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, width = 3840, height = 2160, refreshRate = 24.0f),
            DisplayModeCandidate(modeId = 2, width = 3840, height = 2160, refreshRate = 50.0f),
            DisplayModeCandidate(modeId = 3, width = 3840, height = 2160, refreshRate = 60.0f),
        )
        val picked = AutoFrameRateController.selectBestCandidate(
            candidates = modes,
            currentModeId = 3,
            contentFps = 25.0f,
        )
        assertEquals(2, picked?.modeId)
    }
}
