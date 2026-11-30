package com.harbor.tv.ui.components

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusNavigationTest {

    @Test
    fun computeGridEdgeFlags_handlesSingleItem() {
        assertEquals(
            GridEdgeFlags(isFirstRow = true, isLastRow = true, isFirstCol = true, isLastColOrItem = true),
            computeGridEdgeFlags(index = 0, totalCount = 1, columns = 6),
        )
    }

    @Test
    fun computeGridEdgeFlags_handlesPartialLastRow() {
        // 8 items in 5 columns -> row 0: 0..4, row 1: 5..7
        assertEquals(
            GridEdgeFlags(isFirstRow = true, isLastRow = false, isFirstCol = true, isLastColOrItem = false),
            computeGridEdgeFlags(index = 0, totalCount = 8, columns = 5),
        )
        assertEquals(
            GridEdgeFlags(isFirstRow = true, isLastRow = false, isFirstCol = false, isLastColOrItem = true),
            computeGridEdgeFlags(index = 4, totalCount = 8, columns = 5),
        )
        assertEquals(
            GridEdgeFlags(isFirstRow = false, isLastRow = true, isFirstCol = true, isLastColOrItem = false),
            computeGridEdgeFlags(index = 5, totalCount = 8, columns = 5),
        )
        assertEquals(
            GridEdgeFlags(isFirstRow = false, isLastRow = true, isFirstCol = false, isLastColOrItem = true),
            computeGridEdgeFlags(index = 7, totalCount = 8, columns = 5),
        )
    }

    @Test
    fun computeGridEdgeFlags_handlesExactMultipleRows() {
        // 6 items in 3 columns -> row 0: 0,1,2; row 1: 3,4,5
        assertEquals(
            GridEdgeFlags(isFirstRow = true, isLastRow = false, isFirstCol = false, isLastColOrItem = true),
            computeGridEdgeFlags(index = 2, totalCount = 6, columns = 3),
        )
        assertEquals(
            GridEdgeFlags(isFirstRow = false, isLastRow = true, isFirstCol = true, isLastColOrItem = false),
            computeGridEdgeFlags(index = 3, totalCount = 6, columns = 3),
        )
        assertEquals(
            GridEdgeFlags(isFirstRow = false, isLastRow = true, isFirstCol = false, isLastColOrItem = true),
            computeGridEdgeFlags(index = 5, totalCount = 6, columns = 3),
        )
    }

    @Test
    fun computeGridEdgeFlags_handlesOutOfBoundsGracefully() {
        val empty = GridEdgeFlags(isFirstRow = false, isLastRow = false, isFirstCol = false, isLastColOrItem = false)
        assertEquals(empty, computeGridEdgeFlags(index = 0, totalCount = 0, columns = 4))
        assertEquals(empty, computeGridEdgeFlags(index = -1, totalCount = 3, columns = 4))
        assertEquals(empty, computeGridEdgeFlags(index = 3, totalCount = 3, columns = 4))
    }

    @Test
    fun dialogSelectKeyGate_consumesHeldRepeatsAndUnpairedRelease_thenAllowsFreshPress() {
        val gate = DialogSelectKeyGate()
        listOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
        ).forEach { code ->
            assertTrue(gate.shouldConsume(code, isKeyDown = true, isKeyUp = false, repeatCount = 2))
            assertTrue(gate.shouldConsume(code, isKeyDown = false, isKeyUp = true, repeatCount = 0))

            // Fresh press + release passes through
            assertFalse(gate.shouldConsume(code, isKeyDown = true, isKeyUp = false, repeatCount = 0))
            assertFalse(gate.shouldConsume(code, isKeyDown = false, isKeyUp = true, repeatCount = 0))
        }
    }

    @Test
    fun dialogSelectKeyGate_consumesImmediateUnpairedKeyUp_andIgnoresNonSelectKeys() {
        val gate = DialogSelectKeyGate()
        assertTrue(gate.shouldConsume(KeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = false, isKeyUp = true, repeatCount = 0))
        assertFalse(gate.shouldConsume(KeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, isKeyUp = false, repeatCount = 0))
        assertFalse(gate.shouldConsume(KeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = false, isKeyUp = true, repeatCount = 0))

        assertFalse(gate.shouldConsume(KeyEvent.KEYCODE_DPAD_DOWN, isKeyDown = true, isKeyUp = false, repeatCount = 0))
        assertFalse(gate.shouldConsume(KeyEvent.KEYCODE_DPAD_DOWN, isKeyDown = false, isKeyUp = true, repeatCount = 0))
        assertFalse(gate.shouldConsume(KeyEvent.KEYCODE_BACK, isKeyDown = false, isKeyUp = true, repeatCount = 0))
    }
}
