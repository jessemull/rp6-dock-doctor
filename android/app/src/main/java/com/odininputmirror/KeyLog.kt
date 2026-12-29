package com.odininputmirror

import android.view.KeyEvent
import com.odininputmirror.data.AppLog

/**
 * Writes each button press that can click or leave a screen into the app's log, with where it came
 * from, so an action nobody meant to take can be traced to what pressed it. Directions are left out.
 */
internal object KeyLog {
    private const val TAG = "Keys"

    fun received(event: KeyEvent) {
        // The app's own keys come back through here with no real device; [sent] has them.
        if (event.deviceId <= 0) return
        write(line(event, event.device?.name ?: "no device"))
    }

    fun sent(event: KeyEvent) = write(line(event, "the app"))

    private fun write(line: String?) {
        if (line != null) AppLog.later(TAG, line)
    }

    /** The log line for [event], or null when it is not a press worth keeping. */
    fun line(
        event: KeyEvent,
        from: String,
    ): String? {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || !matters(event.keyCode)) return null
        val name = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
        return "$name (scan ${event.scanCode}) from $from"
    }

    private fun matters(keyCode: Int): Boolean =
        KeyEvent.isGamepadButton(keyCode) ||
            keyCode == KeyEvent.KEYCODE_BACK ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER
}
