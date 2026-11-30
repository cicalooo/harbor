package com.harbor.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationPolicyTest {

    @Test
    fun resolveRootShortBack_expandsPipFromHomeOrRail() {
        assertEquals(
            ShortBackOutcome.EXPAND_PIP,
            resolveRootShortBack(NavDest.HOME, railFocused = false, playerMode = PlayerDisplayMode.PIP),
        )
        assertEquals(
            ShortBackOutcome.EXPAND_PIP,
            resolveRootShortBack(NavDest.HOME, railFocused = true, playerMode = PlayerDisplayMode.PIP),
        )
        assertEquals(
            ShortBackOutcome.EXPAND_PIP,
            resolveRootShortBack(NavDest.MOVIES, railFocused = true, playerMode = PlayerDisplayMode.PIP),
        )
    }

    @Test
    fun resolveRootShortBack_focusesRailFromSubscreenContentThenGoesHomeFromRail() {
        assertEquals(
            ShortBackOutcome.FOCUS_RAIL,
            resolveRootShortBack(NavDest.MOVIES, railFocused = false, playerMode = PlayerDisplayMode.PIP),
        )
        assertEquals(
            ShortBackOutcome.FOCUS_RAIL,
            resolveRootShortBack(NavDest.SETTINGS, railFocused = false, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            ShortBackOutcome.GO_HOME,
            resolveRootShortBack(NavDest.MOVIES, railFocused = true, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            ShortBackOutcome.SHOW_EXIT_HINT,
            resolveRootShortBack(NavDest.HOME, railFocused = false, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            ShortBackOutcome.SHOW_EXIT_HINT,
            resolveRootShortBack(NavDest.HOME, railFocused = true, playerMode = PlayerDisplayMode.HIDDEN),
        )
    }

    @Test
    fun resolveRootHoldBack_exitsOnHomeOrRailAndFocusesRailOnSubscreen() {
        assertEquals(
            HoldBackOutcome.EXIT_APP,
            resolveRootHoldBack(NavDest.HOME, railFocused = false, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            HoldBackOutcome.EXIT_APP,
            resolveRootHoldBack(NavDest.HOME, railFocused = false, playerMode = PlayerDisplayMode.PIP),
        )
        assertEquals(
            HoldBackOutcome.EXIT_APP,
            resolveRootHoldBack(NavDest.SETTINGS, railFocused = true, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            HoldBackOutcome.FOCUS_RAIL,
            resolveRootHoldBack(NavDest.SOURCES, railFocused = false, playerMode = PlayerDisplayMode.HIDDEN),
        )
        assertEquals(
            HoldBackOutcome.FOCUS_RAIL,
            resolveRootHoldBack(NavDest.MOVIES, railFocused = false, playerMode = PlayerDisplayMode.PIP),
        )
        assertEquals(
            HoldBackOutcome.NONE,
            resolveRootHoldBack(NavDest.HOME, railFocused = false, playerMode = PlayerDisplayMode.FULLSCREEN),
        )
    }
}
