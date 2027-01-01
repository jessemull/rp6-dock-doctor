package com.odininputmirror.ui

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** What a key did to a number being changed with a controller. */
internal sealed class Adjusted {
    data class To(
        val number: Long,
    ) : Adjusted()

    data object Save : Adjusted()

    data object Cancel : Adjusted()
}

/**
 * Changing a number with the D-pad: Left and Right lower and raise it, A saves and Back cancels. A held
 * direction arrives as quick taps, so steps close together count as a hold and grow larger.
 */
internal class NumberAdjustment(
    private val nowMs: () -> Long = SystemClock::uptimeMillis,
) {
    var active by mutableStateOf(false)
        private set

    private var direction = 0
    private var steps = 0
    private var lastStepMs = 0L

    fun start() {
        active = true
        direction = 0
    }

    fun end() {
        active = false
    }

    /** Whether [event] was taken; [onChange] gets what it did, if anything. */
    fun onKey(
        event: KeyEvent,
        number: Long,
        max: Long,
        onChange: (Adjusted) -> Unit,
    ): Boolean {
        if (!active) return false
        val down = event.type == KeyEventType.KeyDown
        when (event.key) {
            Key.DirectionLeft -> if (down) onChange(Adjusted.To(step(number, -1, max)))
            Key.DirectionRight -> if (down) onChange(Adjusted.To(step(number, 1, max)))
            // Taken, so that a slip of the D-pad does not leave the row.
            Key.DirectionUp, Key.DirectionDown -> Unit
            // On release, or the row would read the release as a press to start again.
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!down) onChange(Adjusted.Save)
            Key.Back, Key.Escape -> if (!down) onChange(Adjusted.Cancel)
            else -> return false
        }
        return true
    }

    private fun step(
        number: Long,
        towards: Int,
        max: Long,
    ): Long {
        val now = nowMs()
        val held = towards == direction && now - lastStepMs <= HELD_GAP_MS
        steps = if (held) steps + 1 else 0
        direction = towards
        lastStepMs = now
        val size = if (steps >= HELD_STEPS) LARGE_STEP else SMALL_STEP
        return (number + towards * size).coerceIn(0L, max)
    }

    private companion object {
        const val SMALL_STEP = 50L
        const val LARGE_STEP = 250L
        const val HELD_STEPS = 5

        // Longer than the activity's repeat interval for a held direction.
        const val HELD_GAP_MS = 200L
    }
}
