package com.odininputmirror.ui

import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import com.odininputmirror.KeyLog
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.ui.profile.AndroidPadInput
import java.util.concurrent.ConcurrentHashMap

/**
 * What a controller's face buttons do on screen when Android reads the controller directly, by its
 * saved layout: the same as when docked play forwards it. Without this a pad whose two bottom buttons
 * are swapped in its layout goes Back on the button that selected a moment ago.
 */
class PadFaceKeys {
    // By Android descriptor, then scan code. Entries are kept while a pad is hidden by forwarding, so
    // they are already there when it comes back.
    private val pads = ConcurrentHashMap<String, Map<Int, Int>>()

    // The same without the user's remaps, for the setup screens.
    private val beforeRemaps = ConcurrentHashMap<String, Map<Int, Int>>()

    fun update(
        found: Map<String, Map<Int, Int>>,
        foundBeforeRemaps: Map<String, Map<Int, Int>> = found,
    ) {
        pads.putAll(found)
        beforeRemaps.putAll(foundBeforeRemaps)
    }

    /**
     * What to send in place of [event] from the pad [descriptor], or null to leave it alone. While a
     * [setup] screen is open a remap being edited must not change how that screen is driven, as when
     * docked, so the pad's own layout is used.
     */
    fun translate(
        event: KeyEvent,
        descriptor: String? = event.device?.descriptor,
        setup: Boolean = AndroidPadInput.active != null,
    ): KeyEvent? {
        if (descriptor == null || !isFromPad(event)) return null
        val keyCode = (if (setup) beforeRemaps else pads)[descriptor]?.get(event.scanCode) ?: return null
        // No source: what comes back through here is not translated again.
        return KeyEvent(event.downTime, event.eventTime, event.action, keyCode, event.repeatCount)
    }

    companion object {
        // Evdev code to the role Android's stock gamepad layout gives it.
        private val NATIVE =
            mapOf(
                0x130 to GamepadRole.A,
                0x131 to GamepadRole.B,
                0x133 to GamepadRole.X,
                0x134 to GamepadRole.Y,
            )

        private val KEYS =
            mapOf(
                GamepadRole.A to KeyEvent.KEYCODE_DPAD_CENTER,
                GamepadRole.B to KeyEvent.KEYCODE_BACK,
                GamepadRole.X to KeyEvent.KEYCODE_BUTTON_X,
                GamepadRole.Y to KeyEvent.KEYCODE_BUTTON_Y,
            )

        /** The face buttons of a pad that [roleOf] plays differently from how Android reads them. */
        fun differences(roleOf: (Int) -> GamepadRole?): Map<Int, Int> =
            NATIVE.entries
                .mapNotNull { (code, native) ->
                    val played = roleOf(code)?.takeIf { it != native } ?: return@mapNotNull null
                    KEYS[played]?.let { code to it }
                }.toMap()
    }
}

/** [PadFaceKeys] for a dialog or menu, which is a window the activity's key handling never sees. */
internal fun Modifier.padFaceKeys(): Modifier =
    composed {
        val view: View = LocalView.current
        val keys = LocalGamepadBridge.current.faceKeys
        onPreviewKeyEvent { pressed ->
            KeyLog.received(pressed.nativeKeyEvent)
            val translated = keys.translate(pressed.nativeKeyEvent) ?: return@onPreviewKeyEvent false
            KeyLog.sent(translated)
            view.rootView.dispatchKeyEvent(translated)
            true
        }
    }
