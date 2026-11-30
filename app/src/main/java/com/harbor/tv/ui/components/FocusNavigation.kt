package com.harbor.tv.ui.components

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

data class GridEdgeFlags(
    val isFirstRow: Boolean,
    val isLastRow: Boolean,
    val isFirstCol: Boolean,
    val isLastColOrItem: Boolean,
)

/**
 * Computes row and column boundary flags for a 0-indexed item inside a [columns]-column grid.
 */
fun computeGridEdgeFlags(index: Int, totalCount: Int, columns: Int): GridEdgeFlags {
    if (totalCount <= 0 || columns <= 0 || index < 0 || index >= totalCount) {
        return GridEdgeFlags(
            isFirstRow = false,
            isLastRow = false,
            isFirstCol = false,
            isLastColOrItem = false,
        )
    }
    val lastRowStart = ((totalCount - 1) / columns) * columns
    return GridEdgeFlags(
        isFirstRow = index < columns,
        isLastRow = index >= lastRowStart,
        isFirstCol = index % columns == 0,
        isLastColOrItem = (index + 1) % columns == 0 || index == totalCount - 1,
    )
}

/**
 * Clamps specified D-pad edges to [FocusRequester.Cancel] to prevent 2D spatial focus leaks.
 */
fun Modifier.containFocusEdges(
    blockLeft: Boolean = false,
    blockRight: Boolean = false,
    blockUp: Boolean = false,
    blockDown: Boolean = false,
): Modifier = focusProperties {
    if (blockLeft) left = FocusRequester.Cancel
    if (blockRight) right = FocusRequester.Cancel
    if (blockUp) up = FocusRequester.Cancel
    if (blockDown) down = FocusRequester.Cancel
}

/**
 * Applies deterministic D-pad containment and edge targets for cells in a fixed-column grid.
 */
fun Modifier.gridEdgeProperties(
    index: Int,
    totalCount: Int,
    columns: Int,
    leftTarget: FocusRequester? = null,
    upTarget: FocusRequester? = null,
    blockLeft: Boolean = false,
    blockUp: Boolean = false,
    blockRightOnLast: Boolean = true,
    blockDownOnLastRow: Boolean = true,
): Modifier {
    val flags = computeGridEdgeFlags(index, totalCount, columns)
    return focusProperties {
        if (blockRightOnLast && flags.isLastColOrItem) right = FocusRequester.Cancel
        if (blockDownOnLastRow && flags.isLastRow) down = FocusRequester.Cancel
        if (flags.isFirstCol) {
            if (blockLeft) left = FocusRequester.Cancel
            else if (leftTarget != null) left = leftTarget
        }
        if (flags.isFirstRow) {
            if (blockUp) up = FocusRequester.Cancel
            else if (upTarget != null) up = upTarget
        }
    }
}

/**
 * Applies deterministic D-pad containment and edge targets for vertical list rows.
 */
fun Modifier.listEdgeProperties(
    index: Int,
    totalCount: Int,
    leftTarget: FocusRequester? = null,
    upTarget: FocusRequester? = null,
    blockLeft: Boolean = false,
    blockRight: Boolean = true,
    blockUp: Boolean = false,
    blockDownOnLast: Boolean = true,
): Modifier = focusProperties {
    if (blockRight) right = FocusRequester.Cancel
    if (blockDownOnLast && index == totalCount - 1) down = FocusRequester.Cancel
    if (blockLeft) left = FocusRequester.Cancel
    else if (leftTarget != null) left = leftTarget
    if (index == 0) {
        if (blockUp) up = FocusRequester.Cancel
        else if (upTarget != null) up = upTarget
    }
}

/**
 * Requests focus across frame boundaries instead of arbitrary wall-clock sleeps.
 */
suspend fun FocusRequester.requestFocusWithRetry(attempts: Int = 6): Boolean {
    repeat(attempts) {
        val ok = runCatching {
            requestFocus()
            true
        }.getOrDefault(false)
        if (ok) return true
        withFrameNanos { }
    }
    return false
}

/**
 * Ignores held select repeats and the unpaired KeyUp that follow opening a dialog via onLongClick.
 */
class DialogSelectKeyGate {
    private var sawFreshDown = false

    fun shouldConsume(keyCode: Int, isKeyDown: Boolean, isKeyUp: Boolean, repeatCount: Int): Boolean {
        val isSelectKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (!isSelectKey) return false
        if (isKeyDown) {
            return if (repeatCount == 0) {
                sawFreshDown = true
                false
            } else {
                true
            }
        }
        if (isKeyUp) {
            return if (!sawFreshDown) {
                true
            } else {
                sawFreshDown = false
                false
            }
        }
        return false
    }
}

@Composable
fun Modifier.guardDialogSelectKeyUp(): Modifier {
    val gate = remember { DialogSelectKeyGate() }
    return onPreviewKeyEvent { ev ->
        val native = ev.nativeKeyEvent
        gate.shouldConsume(
            keyCode = native.keyCode,
            isKeyDown = ev.type == KeyEventType.KeyDown,
            isKeyUp = ev.type == KeyEventType.KeyUp,
            repeatCount = native.repeatCount,
        )
    }
}
