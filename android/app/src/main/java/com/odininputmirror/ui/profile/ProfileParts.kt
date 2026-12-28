package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import com.odininputmirror.R
import com.odininputmirror.ui.LocalGamepadBridge
import kotlinx.coroutines.delay

/**
 * The node [AnchorFocus] is trying to land on, plus whether that node is actually focused.
 *
 * [FocusRequester.requestFocus] returns success as soon as the node exists, including when the previous
 * owner was just destroyed and the focus never arrives. [observed] is set from the node's own
 * `onFocusChanged`, which is the same signal [com.odininputmirror.ui.MirrorScreen] waits on.
 */
internal class FocusAnchor {
    val requester = FocusRequester()

    @Volatile
    var observed: Boolean = false
}

/**
 * Put the D-pad's focus on [anchor] when a screen opens or its panel changes.
 *
 * The handheld opens windows in Touch input mode, where requestFocus() is a silent no-op, so the mode
 * is left first and the request retried across a few frames. The loop stops when the anchor node
 * reports focus, not when requestFocus() returns.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun AnchorFocus(
    anchor: FocusAnchor,
    key: Any?,
    enabled: Boolean = true,
) {
    val inputModeManager = LocalInputModeManager.current
    LaunchedEffect(key, enabled) {
        if (!enabled) return@LaunchedEffect
        // A panel change reuses this anchor. The previous node may still be marked focused until it
        // leaves the tree; clear that so the new node has to take focus itself.
        anchor.observed = false
        repeat(24) {
            if (anchor.observed) return@LaunchedEffect
            inputModeManager.requestInputMode(InputMode.Keyboard)
            runCatching { anchor.requester.requestFocus() }
            delay(50)
        }
    }
}

internal fun Modifier.anchoredBy(anchor: FocusAnchor): Modifier =
    focusRequester(anchor.requester).onFocusChanged {
        anchor.observed =
            it.isFocused
    }

/** Ends a test that [lost] its controller, and reports when the screen leaves or returns. */
@Composable
internal fun SessionEffects(
    lost: Boolean,
    endTest: () -> Unit,
    onShown: (Boolean) -> Unit,
) {
    // Nothing lights any more, and the hold that ends testing can no longer be seen.
    LaunchedEffect(lost) { if (lost) endTest() }
    LifecycleStartEffect(Unit) {
        onShown(true)
        onStopOrDispose { onShown(false) }
    }
}

/**
 * Keeps the pad's buttons from working the screen while it is tried. Undocked its own events are
 * already held back where they are read.
 */
@Composable
internal fun SilencePadWhileTesting(
    testing: Boolean,
    undocked: Boolean,
) {
    val gamepad = LocalGamepadBridge.current
    val silenced = testing && !undocked
    DisposableEffect(gamepad, silenced) {
        gamepad.padSilenced = silenced
        onDispose { gamepad.padSilenced = false }
    }
}

/**
 * The line to show while the controller is disconnected, or null. Press to Map has nothing to listen
 * to then, so it is switched to navigating; what it holds stays, to be saved or carried on with.
 */
@Composable
internal fun lostPadLine(
    disconnected: Boolean,
    listening: Boolean,
    pause: () -> Unit,
): String? {
    LaunchedEffect(disconnected, listening) { if (disconnected && listening) pause() }
    return if (disconnected) stringResource(R.string.controller_setup_disconnected) else null
}
