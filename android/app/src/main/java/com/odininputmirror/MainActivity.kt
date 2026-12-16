package com.odininputmirror

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import com.odininputmirror.data.AppLog
import com.odininputmirror.ui.MirrorScreen
import com.odininputmirror.ui.MirrorViewModel
import com.odininputmirror.ui.theme.DockingEnhancerTheme
import kotlin.math.abs

/**
 * DEVICE-CHECK: .cursor/review/criteria/device.md (DEV-01). Launch the app, deny Bluetooth connect,
 * and confirm a message tells you to grant it so controllers can reconnect after a reboot.
 * Not hosted by a JVM test.
 */
class MainActivity : ComponentActivity() {
    // The Compose screen registers how to scroll itself; the right stick feeds it pixel deltas.
    var scrollConsumer: ((Float) -> Unit)? = null

    // The Compose screen registers how to anchor gamepad focus. We invoke it once the window gains
    // focus because FocusRequester.requestFocus() silently no-ops while the window is unfocused —
    // which is why focus never landed on launch until a button press handed it out by default.
    var onWindowFocused: (() -> Unit)? = null

    // True while a text field holds focus / soft keyboard — window-focus re-anchor must not steal it.
    @Volatile
    var suppressFocusAnchor: Boolean = false

    private val handler = Handler(Looper.getMainLooper())

    private var stickY = 0f
    private val scrollRunnable = object : Runnable {
        override fun run() {
            if (abs(stickY) >= STICK_DEADZONE) {
                scrollConsumer?.invoke(stickY * SCROLL_SPEED_PX)
                handler.postDelayed(this, SCROLL_FRAME_MS)
            }
        }
    }

    private var hatDirection = 0
    private val hatRepeat = object : Runnable {
        override fun run() {
            if (hatDirection != 0) {
                sendDpadTap(hatDirection)
                handler.postDelayed(this, HAT_REPEAT_MS)
            }
        }
    }

    /**
     * After a pad disconnects, Android often delivers a stale button KeyUp (and axis noise) onto
     * whatever focus landed on next — commonly the Dock rail item — which Compose treats as a click
     * and switches tabs. Ignore activation keys briefly; also clear stick/hat navigation state.
     */
    @Volatile
    private var ignoreActivationUntilElapsed = 0L

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) = Unit
        override fun onInputDeviceRemoved(deviceId: Int) {
            ignoreActivationUntilElapsed = SystemClock.elapsedRealtime() + INPUT_REMOVE_GUARD_MS
            handler.removeCallbacks(hatRepeat)
            handler.removeCallbacks(scrollRunnable)
            hatDirection = 0
            stickY = 0f
        }
    }

    // Bluetooth only at startup. Do NOT auto-request POST_NOTIFICATIONS here: turning notifications
    // off in system settings revokes the runtime grant, and a later Activity recreate would pop the
    // system "Allow … notifications?" dialog again — including when returning from the wizard or
    // Settings toggle. Notifications are opted into via Setup / Settings (settings screen or Allow).
    // A Bluetooth denial is said out loud; notification state is already visible in those UIs.
    private val requestStartupPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted[Manifest.permission.BLUETOOTH_CONNECT] == false) {
                AppLog.w(TAG, "BLUETOOTH_CONNECT denied; controllers will not auto-connect after reboot")
                Toast.makeText(this, R.string.bluetooth_connect_denied, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestStartupPermissionsIfNeeded()
        setContent {
            DockingEnhancerTheme {
                val vm: MirrorViewModel = viewModel(factory = MirrorViewModel.factory(applicationContext))
                MirrorScreen(viewModel = vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        MirrorStateStore.setUiVisible(true)
        val inputManager = getSystemService(INPUT_SERVICE) as InputManager
        inputManager.registerInputDeviceListener(inputDeviceListener, handler)
    }

    override fun onStop() {
        val inputManager = getSystemService(INPUT_SERVICE) as InputManager
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
        super.onStop()
        MirrorStateStore.setUiVisible(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP &&
            SystemClock.elapsedRealtime() < ignoreActivationUntilElapsed &&
            isActivationKey(event.keyCode)
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requestStartupPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            return
        }
        requestStartupPermissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
    }

    // Make the app fully gamepad-drivable, the way a handheld user expects:
    //  - The LEFT analog stick moves focus between the interactive controls (push it in any of the
    //    four directions to walk through the cards, switches, and button). Compose auto-scrolls the
    //    focused control into view, so focus navigation also handles most of the scrolling.
    //  - The D-pad (reported as hat axes by most controllers) does the same thing, so either input
    //    works. Both are translated into D-pad key events that Compose's focus system understands.
    //  - The RIGHT analog stick free-scrolls the page. This keeps non-focusable areas — the header
    //    and status text — reachable, and keeps the page scrollable even while the mirror locks
    //    every control except the primary button (when focus navigation has nowhere to go).
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) {
            // While a text field owns focus / IME, do not inject D-pad focus walks or free-scroll —
            // those steal the caret and dismiss editing on Retroid. Scroll still works via touch.
            if (suppressFocusAnchor) return true
            // Drop stick/hat noise right after a pad disappears (same window as activation guard).
            if (SystemClock.elapsedRealtime() < ignoreActivationUntilElapsed) return true
            handleStickScroll(event.getAxisValue(MotionEvent.AXIS_RZ))
            handleFocusNav(event)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun handleStickScroll(y: Float) {
        val wasActive = abs(stickY) >= STICK_DEADZONE
        stickY = y
        val isActive = abs(y) >= STICK_DEADZONE
        if (isActive && !wasActive) {
            handler.post(scrollRunnable)
        } else if (!isActive && wasActive) {
            handler.removeCallbacks(scrollRunnable)
        }
    }

    // Drive focus from whichever directional input is engaged — the D-pad hat or the left stick
    // pushed past its (larger) travel threshold. A direction only fires once per "push": it taps
    // immediately, then auto-repeats while held, and resets when the input returns to center.
    private fun handleFocusNav(event: MotionEvent) {
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val leftX = event.getAxisValue(MotionEvent.AXIS_X)
        val leftY = event.getAxisValue(MotionEvent.AXIS_Y)
        // Prefer the hat when it is engaged; otherwise read the left stick past its threshold.
        val x = if (abs(hatX) >= 0.5f) hatX else leftX.takeIf { abs(it) >= STICK_FOCUS_THRESHOLD } ?: 0f
        val y = if (abs(hatY) >= 0.5f) hatY else leftY.takeIf { abs(it) >= STICK_FOCUS_THRESHOLD } ?: 0f
        val direction = when {
            y <= -0.5f -> KeyEvent.KEYCODE_DPAD_UP
            y >= 0.5f -> KeyEvent.KEYCODE_DPAD_DOWN
            x <= -0.5f -> KeyEvent.KEYCODE_DPAD_LEFT
            x >= 0.5f -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> 0
        }
        if (direction == hatDirection) return
        handler.removeCallbacks(hatRepeat)
        hatDirection = direction
        if (direction != 0) {
            sendDpadTap(direction)
            handler.postDelayed(hatRepeat, HAT_INITIAL_MS)
        }
    }

    private fun sendDpadTap(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        injectKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        injectKey(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    // androidx.core.app.ComponentActivity.dispatchKeyEvent is @RestrictTo, so calling it from here
    // fails lint. This is the public half of Activity's own dispatch: the window first, then the
    // activity callback, after counting the tap as user interaction.
    private fun injectKey(event: KeyEvent) {
        onUserInteraction()
        val win = window
        if (win.superDispatchKeyEvent(event)) return
        event.dispatch(this, win.decorView.keyDispatcherState, this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        android.util.Log.i(
            "DebounceField",
            "windowFocus hasFocus=$hasFocus suppressFocusAnchor=$suppressFocusAnchor willAnchor=${hasFocus && !suppressFocusAnchor}",
        )
        if (hasFocus && !suppressFocusAnchor) onWindowFocused?.invoke()
    }


    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(scrollRunnable)
        handler.removeCallbacks(hatRepeat)
        stickY = 0f
        hatDirection = 0
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val STICK_DEADZONE = 0.25f
        // Focus navigation needs a firmer push than scrolling so a resting/drifting stick can't
        // skip focus between controls; the scroll deadzone stays loose for smooth scrolling.
        private const val STICK_FOCUS_THRESHOLD = 0.6f
        private const val SCROLL_SPEED_PX = 34f
        private const val SCROLL_FRAME_MS = 16L
        private const val HAT_INITIAL_MS = 350L
        private const val HAT_REPEAT_MS = 140L
        private const val INPUT_REMOVE_GUARD_MS = 400L

        private fun isActivationKey(keyCode: Int): Boolean = when (keyCode) {
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_SPACE,
            -> true
            else -> false
        }
    }
}
