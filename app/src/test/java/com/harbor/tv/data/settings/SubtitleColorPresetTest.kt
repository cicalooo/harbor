package com.harbor.tv.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleColorPresetTest {

    @Test
    fun defaultSubtitleColorFontAndEdgeMatchSbsBroadcast() {
        val defaults = AppSettings()
        assertEquals(SubtitleColorPreset.YELLOW, defaults.subtitleColor)
        assertEquals(0xFFE600, defaults.subtitleColor.sdrRgb)
        assertEquals(0xB8A81A, defaults.subtitleColor.hdrSafeRgb)
        assertEquals(SubtitleFontPreset.SBS_REGULAR, defaults.subtitleFont)
        assertEquals(SubtitleEdgePreset.OUTLINE, defaults.subtitleEdge)
        assertEquals(SubtitleColorPreset.YELLOW, SubtitleColorPreset.fromId(null))
        assertEquals(SubtitleColorPreset.YELLOW, SubtitleColorPreset.fromId("unknown"))
        assertEquals(SubtitleColorPreset.CYAN, SubtitleColorPreset.fromId("CYAN"))
        assertEquals(SubtitleFontPreset.SBS_BOLD, SubtitleFontPreset.fromId("SBS_BOLD"))
        assertEquals(SubtitleEdgePreset.DROP_SHADOW, SubtitleEdgePreset.fromId("DROP_SHADOW"))
    }
}
