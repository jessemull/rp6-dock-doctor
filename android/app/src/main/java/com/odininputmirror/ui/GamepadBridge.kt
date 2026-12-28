package com.odininputmirror.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import com.odininputmirror.ui.profile.NavPress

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
     * Which pad a button or D-pad press came from. Called on the main thread for the first event of
     * each press; the event is still handled as usual.
     */
    var padPressListener: ((InputDevice) -> Unit)? = null

    /**
     * How to act on a press read from the docked controller's raw stream, by its own meaning: the
     * setup screen navigates this way while [com.odininputmirror.ui.profile.RawNavGate] drops what
     * Android receives from it.
     */
    var navigate: ((NavPress) -> Unit)? = null

    /** True while a text field holds focus / soft keyboard; window-focus re-anchoring must not steal it. */
    @Volatile
    var suppressFocusAnchor: Boolean = false

    /** How each controller's face buttons play, for when Android reads one directly. */
    val faceKeys = PadFaceKeys()

    /** Read [faceKeys] again: controllers came or went, or a layout may have been saved. */
    var reloadFaceKeys: (() -> Unit)? = null

    /** The pad is being tried on screen: its buttons must not work anything. */
    var padSilenced: Boolean = false

    // Menus are windows of their own, newest last. What the activity injects has to go to the one on top.
    private val windows = mutableListOf<View>()

    val topWindow: View? get() = windows.lastOrNull()

    fun addWindow(root: View) {
        windows += root
    }

    fun removeWindow(root: View) {
        windows -= root
    }
}

/** Whether a key came from a pad. The D-pad taps the activity injects carry no source. */
internal fun isFromPad(event: KeyEvent): Boolean =
    event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)

/**
 * Keeps a silenced pad's buttons from working the screen, including the release of one that was still
 * held when the silence ended: letting go of the hold that ends a test must not click anything.
 */
class SilencedPadKeys {
    private val held = mutableSetOf<Pair<Int, Int>>()

    /** Whether the screen must not see this pad key. */
    fun consume(
        deviceId: Int,
        keyCode: Int,
        action: Int,
        silenced: Boolean,
    ): Boolean {
        val key = deviceId to keyCode
        if (silenced) {
            if (action == KeyEvent.ACTION_DOWN) held += key else held -= key
            return true
        }
        if (key !in held) return false
        if (action == KeyEvent.ACTION_UP) held -= key
        return true
    }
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
