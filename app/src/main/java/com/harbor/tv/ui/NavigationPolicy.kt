package com.harbor.tv.ui

enum class PlayerDisplayMode {
    HIDDEN,
    FULLSCREEN,
    PIP,
}

enum class ShortBackOutcome {
    EXPAND_PIP,
    FOCUS_RAIL,
    GO_HOME,
    SHOW_EXIT_HINT,
}

enum class HoldBackOutcome {
    EXIT_APP,
    FOCUS_RAIL,
    NONE,
}

/**
 * Pure root-level Back & Hold-Back decision rules for Harbor's persistent-player navigation.
 */
fun resolveRootShortBack(
    currentDest: NavDest,
    railFocused: Boolean,
    playerMode: PlayerDisplayMode,
): ShortBackOutcome = when {
    (currentDest == NavDest.HOME || railFocused) && playerMode == PlayerDisplayMode.PIP ->
        ShortBackOutcome.EXPAND_PIP
    !railFocused && currentDest != NavDest.HOME ->
        ShortBackOutcome.FOCUS_RAIL
    railFocused && currentDest != NavDest.HOME ->
        ShortBackOutcome.GO_HOME
    else ->
        ShortBackOutcome.SHOW_EXIT_HINT
}

fun resolveRootHoldBack(
    currentDest: NavDest,
    railFocused: Boolean,
    playerMode: PlayerDisplayMode,
): HoldBackOutcome = when {
    playerMode == PlayerDisplayMode.FULLSCREEN ->
        HoldBackOutcome.NONE
    currentDest == NavDest.HOME || railFocused ->
        HoldBackOutcome.EXIT_APP
    else ->
        HoldBackOutcome.FOCUS_RAIL
}
