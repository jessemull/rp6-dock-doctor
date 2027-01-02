package com.odininputmirror

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.odininputmirror.data.AppLog
import com.odininputmirror.ui.GamepadBridge
import com.odininputmirror.ui.HeldDirections
import com.odininputmirror.ui.HeldScroll
import com.odininputmirror.ui.LocalGamepadBridge
import com.odininputmirror.ui.MirrorScreen
import com.odininputmirror.ui.MirrorViewModel
import com.odininputmirror.ui.SilencedPadKeys
import com.odininputmirror.ui.exposeTestIds
import com.odininputmirror.ui.isFromPad
import com.odininputmirror.ui.profile.AndroidPadInput
import com.odininputmirror.ui.profile.NavKey
import com.odininputmirror.ui.profile.NavPress
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.stickScrollPx
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private val gamepad = GamepadBridge()

    private val silencedKeys = SilencedPadKeys()

    private val handler = Handler(Looper.getMainLooper())

    private val scroll = HeldScroll(STICK_DEADZONE)
    private var scrolledAtNanos = 0L
    private val scrollFrame =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (scroll.y == 0f) return
                gamepad.scrollConsumer?.invoke(stickScrollPx(scroll.y, frameTimeNanos - scrolledAtNanos))
                scrolledAtNanos = frameTimeNanos
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

    private val directions = HeldDirections()
    private val hatRepeat =
        object : Runnable {
            override fun run() {
                if (directions.held != 0) {
                    sendDpadTap(directions.held)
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

    private val reloadFaceKeys = Runnable { gamepad.reloadFaceKeys?.invoke() }

    // A controller connecting is several events in a row, and each would be another slow read.
    private fun reloadFaceKeysOnceQuiet() {
        handler.removeCallbacks(reloadFaceKeys)
        handler.postDelayed(reloadFaceKeys, DEVICE_QUIET_MS)
    }

    private val inputDeviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = reloadFaceKeysOnceQuiet()

            override fun onInputDeviceChanged(deviceId: Int) = reloadFaceKeysOnceQuiet()

            override fun onInputDeviceRemoved(deviceId: Int) {
                ignoreActivationUntilElapsed = SystemClock.elapsedRealtime() + INPUT_REMOVE_GUARD_MS
                stopRepeats()
            }
        }

    private val requestStartupPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted[Manifest.permission.BLUETOOTH_CONNECT] == false) {
                AppLog.w(TAG, "BLUETOOTH_CONNECT denied; no reconnecting a dropped controller and no battery levels")
                Toast.makeText(this, R.string.bluetooth_connect_denied, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestStartupPermissionsIfNeeded()
        setContent {
            CompositionLocalProvider(LocalGamepadBridge provides gamepad) {
                // The window keeps its launch background when the setting changes with the app open.
                val dark = isSystemInDarkTheme()
                LaunchedEffect(dark) { window.setBackgroundDrawableResource(R.color.window_background) }
                DockDoctorTheme(dark) {
                    val vm: MirrorViewModel = viewModel(factory = MirrorViewModel.factory)
                    Box(Modifier.fillMaxSize().exposeTestIds()) { MirrorScreen(viewModel = vm) }
                }
            }
        }
        installActivationKeyGuard()
        gamepad.navigate = ::navigate
    }

    override fun onStart() {
        super.onStart()
        // A started activity may start a foreground service; Application.onCreate may not, because
        // the process is also spawned in the background.
        val started = startSupervisor(TAG)
        MirrorStateStore.setUiVisible(true, wake = !started)
        gamepad.reloadFaceKeys?.invoke()
        val inputManager = getSystemService(INPUT_SERVICE) as InputManager
        inputManager.registerInputDeviceListener(inputDeviceListener, handler)
    }

    override fun onStop() {
        val inputManager = getSystemService(INPUT_SERVICE) as InputManager
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
        handler.removeCallbacks(reloadFaceKeys)
        super.onStop()
        MirrorStateStore.setUiVisible(false)
    }

    // ComponentActivity.dispatchKeyEvent is RestrictedApi for this module, so the disconnect
    // guard sits on the window callback instead of an activity override.
    private fun installActivationKeyGuard() {
        val current = window.callback ?: return
        if (current is ActivationKeyGuard) return
        window.callback = ActivationKeyGuard(current)
    }

    private inner class ActivationKeyGuard(
        private val delegate: Window.Callback,
    ) : Window.Callback by delegate {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            KeyLog.received(event)
            // Undocked setup: the pad being set up feeds the screen and never moves around it.
            if (AndroidPadInput.active?.offerKey(event) == true) return true
            if (isFromPad(event) &&
                silencedKeys.consume(event.deviceId, event.keyCode, event.action, gamepad.padSilenced)
            ) {
                return true
            }
            // The setup screen is navigating from the raw stream: what Android gets from that pad is remapped.
            if (isFromPad(event) && RawNavGate.shared.shouldDrop(event.device)) return true
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && isFromPad(event)) {
                event.device?.let { gamepad.padPressListener?.invoke(it) }
            }
            if (event.action == KeyEvent.ACTION_UP &&
                SystemClock.elapsedRealtime() < ignoreActivationUntilElapsed &&
                isActivationKey(event.keyCode)
            ) {
                return true
            }
            // A pad Android reads directly does what its saved layout says, as when it is forwarded.
            // Setup screens too: a press being captured was already taken above.
            if (dispatchByLayout(event)) return true
            return delegate.dispatchKeyEvent(event)
        }

        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
            if (AndroidPadInput.active?.offerMotion(event) == true) return true
            return delegate.dispatchGenericMotionEvent(event)
        }
    }

    private fun dispatchByLayout(event: KeyEvent): Boolean {
        val translated = gamepad.faceKeys.translate(event) ?: return false
        injectKey(translated)
        return true
    }

    private fun requestStartupPermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_CONNECT
        }
        // Notifications are never asked for: Turn On in setup or Settings opens Android's settings, and
        // asking here would undo the user's choice on the next launch.
        if (needed.isNotEmpty()) {
            requestStartupPermissions.launch(needed.toTypedArray())
        }
    }

    // Left stick and D-pad move Compose focus. Right stick free-scrolls the pane.
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) {
            if (RawNavGate.shared.shouldDrop(event.device)) {
                endHeld(event)
                return true
            }
            // That stream has broken, and will not say that a direction held on it was let go.
            if (RawNavGate.shared.isMapped(event.device) && directions.moved(HeldDirections.RAW, 0)) walk()
            // While a text field owns focus / IME, do not inject D-pad focus walks or free-scroll —
            // those steal the caret and dismiss editing on Retroid. Scroll still works via touch.
            if (gamepad.suppressFocusAnchor) return true
            // Drop stick/hat noise right after a pad disappears (same window as activation guard).
            if (SystemClock.elapsedRealtime() < ignoreActivationUntilElapsed) return true
            handleStickScroll(event.deviceId, event.getAxisValue(MotionEvent.AXIS_RZ))
            handleFocusNav(event)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    // A direction or stick already held when the raw stream took over is let go here; that stream never saw
    // it pushed.
    private fun endHeld(event: MotionEvent) {
        if (directionOf(event) == 0 && directions.moved(event.deviceId, 0)) walk()
        val y = event.getAxisValue(MotionEvent.AXIS_RZ)
        if (abs(y) < STICK_DEADZONE) handleStickScroll(event.deviceId, y)
    }

    private fun handleStickScroll(
        source: Int,
        y: Float,
    ) {
        val wasActive = scroll.y != 0f
        scroll.moved(source, y)
        val isActive = scroll.y != 0f
        if (isActive && !wasActive) {
            scrolledAtNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(scrollFrame)
        } else if (!isActive && wasActive) {
            Choreographer.getInstance().removeFrameCallback(scrollFrame)
        }
    }

    // Drive focus from whichever directional input is engaged — the D-pad hat or the left stick
    // pushed past its (larger) travel threshold. A direction only fires once per "push": it taps
    // immediately, then auto-repeats while held, and resets when the input returns to center.
    private fun handleFocusNav(event: MotionEvent) {
        val direction = directionOf(event)
        if (!directions.moved(event.deviceId, direction)) return
        if (direction != 0) event.device?.let { gamepad.padPressListener?.invoke(it) }
        walk()
    }

    /** The D-pad key [event]'s hat or left stick stands for, or 0. */
    private fun directionOf(event: MotionEvent): Int {
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val leftX = event.getAxisValue(MotionEvent.AXIS_X)
        val leftY = event.getAxisValue(MotionEvent.AXIS_Y)
        // Prefer the hat when it is engaged; otherwise read the left stick past its threshold.
        val x = if (abs(hatX) >= 0.5f) hatX else leftX.takeIf { abs(it) >= STICK_FOCUS_THRESHOLD } ?: 0f
        val y = if (abs(hatY) >= 0.5f) hatY else leftY.takeIf { abs(it) >= STICK_FOCUS_THRESHOLD } ?: 0f
        return when {
            y <= -0.5f -> KeyEvent.KEYCODE_DPAD_UP
            y >= 0.5f -> KeyEvent.KEYCODE_DPAD_DOWN
            x <= -0.5f -> KeyEvent.KEYCODE_DPAD_LEFT
            x >= 0.5f -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> 0
        }
    }

    /** Taps the direction now held, then repeats it. */
    private fun walk() {
        handler.removeCallbacks(hatRepeat)
        if (directions.held == 0) return
        sendDpadTap(directions.held)
        handler.postDelayed(hatRepeat, HAT_INITIAL_MS)
    }

    // A press from the docked controller's raw stream, by what the control is on the pad itself.
    private fun navigate(press: NavPress) {
        val keyCode =
            when (press.key) {
                NavKey.UP -> KeyEvent.KEYCODE_DPAD_UP
                NavKey.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
                NavKey.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                NavKey.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                NavKey.ACTIVATE -> KeyEvent.KEYCODE_DPAD_CENTER
                NavKey.BACK -> KeyEvent.KEYCODE_BACK
                NavKey.RESET -> KeyEvent.KEYCODE_BUTTON_Y
            }
        val direction = press.key in setOf(NavKey.UP, NavKey.DOWN, NavKey.LEFT, NavKey.RIGHT)
        if (direction) {
            // The same tap-then-repeat as the hat, so holding a direction walks the tiles.
            val changed =
                if (press.down) {
                    directions.moved(HeldDirections.RAW, keyCode)
                } else {
                    directions.released(HeldDirections.RAW, keyCode)
                }
            if (changed) walk()
            return
        }
        val now = SystemClock.uptimeMillis()
        injectKey(KeyEvent(now, now, if (press.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun sendDpadTap(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        injectKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        injectKey(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    // Window dispatch first, then this activity as the key target. Counting the tap as user
    // interaction keeps idle timers in step with a real press.
    private fun injectKey(event: KeyEvent) {
        KeyLog.sent(event)
        onUserInteraction()
        gamepad.topWindow?.let {
            it.dispatchKeyEvent(event)
            return
        }
        val win = window
        if (win.superDispatchKeyEvent(event)) return
        event.dispatch(this, win.decorView.keyDispatcherState, this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            // A dialog has its own window and receives the release, so a held direction would repeat on.
            stopRepeats()
        } else if (!gamepad.suppressFocusAnchor) {
            gamepad.onWindowFocused?.invoke()
        }
    }

    override fun onPause() {
        super.onPause()
        stopRepeats()
    }

    private fun stopRepeats() {
        Choreographer.getInstance().removeFrameCallback(scrollFrame)
        handler.removeCallbacks(hatRepeat)
        scroll.clear()
        directions.clear()
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val STICK_DEADZONE = 0.25f

        // Focus navigation needs a firmer push than scrolling so a resting/drifting stick can't
        // skip focus between controls; the scroll deadzone stays loose for smooth scrolling.
        private const val STICK_FOCUS_THRESHOLD = 0.6f
        private const val HAT_INITIAL_MS = 350L
        private const val HAT_REPEAT_MS = 140L
        private const val INPUT_REMOVE_GUARD_MS = 400L

        // How long controller events must have stopped for the buttons to be read again.
        private const val DEVICE_QUIET_MS = 750L

        private fun isActivationKey(keyCode: Int): Boolean =
            when (keyCode) {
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
