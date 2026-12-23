package com.odininputmirror.ui

import android.view.InputDevice
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What the activity's gamepad handling and the screen hand each other. The activity owns one and
 * provides it through [LocalGamepadBridge]; composables register their callbacks on it.
 */
class GamepadBridge {
    /** How to scroll the visible pane; the right stick feeds it pixel deltas. */
    var scrollConsumer: ((Float) -> Unit)? = null

    /**
     * How to anchor gamepad focus, invoked once the window gains focus, because
     * FocusRequester.requestFocus() silently no-ops while the window is unfocused.
     */
    var onWindowFocused: (() -> Unit)? = null

    /**
     * Which pad a button or D-pad press came from, and its key code (a D-pad direction for a hat or
     * stick push). Called on the main thread for the first event of each press; the event is still
     * handled as usual.
     */
    var padPressListener: ((InputDevice, Int) -> Unit)? = null

    /** True while a text field holds focus / soft keyboard; window-focus re-anchoring must not steal it. */
    @Volatile
    var suppressFocusAnchor: Boolean = false
}

/** Previews and tests get a bridge nothing drives. */
val LocalGamepadBridge = staticCompositionLocalOf { GamepadBridge() }

/** Lets the right stick scroll [scroll] while this pane is on screen. */
@Composable
internal fun RightStickScroll(
    bridge: GamepadBridge,
    scroll: ScrollState,
) {
    DisposableEffect(bridge, scroll) {
        val consumer: (Float) -> Unit = { delta -> scroll.dispatchRawDelta(delta) }
        bridge.scrollConsumer = consumer
        onDispose {
            if (bridge.scrollConsumer === consumer) bridge.scrollConsumer = null
        }
    }
}
