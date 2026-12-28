package com.odininputmirror.ui.profile

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.odininputmirror.domain.profile.AxisRange
import com.odininputmirror.domain.profile.LocalPadCapture
import com.odininputmirror.domain.profile.PadEvent
import kotlin.math.roundToInt

/**
 * Which Android input device is a given node: Android has no path on an InputDevice to match. By its
 * [descriptor] when known, which tells two identical pads apart; otherwise by name and ids.
 */
data class PadMatch(
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val descriptor: String? = null,
) {
    fun matches(device: InputDevice): Boolean =
        if (descriptor != null) {
            device.descriptor == descriptor
        } else {
            device.vendorId == vendorId && device.productId == productId && device.name.equals(name, ignoreCase = true)
        }
}

/**
 * Undocked setup: the pad being set up, as Android delivers it, turned back into the events the
 * docked daemon would have read and fed to [capture].
 *
 * Read from [reads], the same node the daemon reads (the firmware's twin when there is one), so a
 * profile made here is the one docked play uses. Buttons come from the key event's scan code, which
 * is the evdev code. Axes come back through the stock gamepad layout file's table, read in reverse;
 * a pad with its own layout file is refused before this is ever built.
 *
 * Every event from [reads] and from [silenced] (the real pad behind a twin) is consumed while the
 * screen is mapping or testing, so the pad never moves around it then. While [navigating], its events
 * reach the screen like any other controller's.
 */
class AndroidPadInput(
    val capture: LocalPadCapture,
    private val reads: PadMatch,
    private val silenced: List<PadMatch> = emptyList(),
) {
    private val last = mutableMapOf<Int, Int>()

    // Keys that went down while consumed, by device and key: their release is consumed too, even once
    // navigating, so letting go of the hold that switched to navigating never clicks anything.
    private val heldWhileConsumed = mutableSetOf<Pair<Int, Int>>()

    @Volatile
    var navigating: Boolean = false

    /** True when [event] came from the pad being set up and is the screen's to ignore. */
    fun offerKey(
        event: KeyEvent,
        device: InputDevice? = event.device,
    ): Boolean {
        if (device == null) return false
        if (!claims(device)) return false
        val held = event.deviceId to event.keyCode
        if (navigating) return event.action == KeyEvent.ACTION_UP && heldWhileConsumed.remove(held)
        if (event.action == KeyEvent.ACTION_DOWN) heldWhileConsumed += held else heldWhileConsumed -= held
        // Synthesized D-pad keys from a hat carry no scan code; the hat itself is read as an axis.
        if (reads.matches(device) && event.scanCode != 0) {
            val value =
                when {
                    event.action == KeyEvent.ACTION_UP -> 0
                    event.repeatCount > 0 -> 2
                    else -> 1
                }
            capture.feed(PadEvent(EV_KEY, event.scanCode, value))
        }
        return true
    }

    /** True when [event] came from the pad being set up and is the screen's to ignore. */
    fun offerMotion(event: MotionEvent): Boolean {
        val device = event.device ?: return false
        if (!claims(device)) return false
        val passThrough = navigating
        if (reads.matches(device) && event.action == MotionEvent.ACTION_MOVE) {
            for ((axis, code) in GENERIC_AXES) {
                val range = device.getMotionRange(axis, event.source) ?: continue
                val travel = travelOf(code, range.min)
                follow(code, rawValue(event.getAxisValue(axis), code), travel)
            }
        }
        return !passThrough
    }

    /**
     * Feed an axis that moved. While navigating it is only noted, so a hat let go then does not
     * swallow its next press.
     */
    internal fun follow(
        code: Int,
        value: Int,
        travel: AxisRange,
    ) {
        if (last.put(code, value) != value && !navigating) capture.feed(PadEvent(EV_ABS, code, value), travel)
    }

    private fun claims(device: InputDevice): Boolean = reads.matches(device) || silenced.any { it.matches(device) }

    companion object {
        /** The one the activity feeds while an undocked setup screen is open. */
        @Volatile
        var active: AndroidPadInput? = null

        private const val EV_KEY = 0x01
        private const val EV_ABS = 0x03
        private const val FULL = 32_767
        private val HATS = 0x10..0x11
        private val HAT = AxisRange(-1, 1, 0)
        private val CENTRED = AxisRange(-FULL, FULL, 0)
        private val ONE_WAY = AxisRange(0, FULL, 0)

        // /system/usr/keylayout/Generic.kl's axis lines: Android axis, then the evdev code it reads.
        val GENERIC_AXES =
            listOf(
                MotionEvent.AXIS_X to 0x00,
                MotionEvent.AXIS_Y to 0x01,
                MotionEvent.AXIS_Z to 0x02,
                MotionEvent.AXIS_RX to 0x03,
                MotionEvent.AXIS_RY to 0x04,
                MotionEvent.AXIS_RZ to 0x05,
                MotionEvent.AXIS_THROTTLE to 0x06,
                MotionEvent.AXIS_RUDDER to 0x07,
                MotionEvent.AXIS_WHEEL to 0x08,
                MotionEvent.AXIS_GAS to 0x09,
                MotionEvent.AXIS_BRAKE to 0x0a,
                MotionEvent.AXIS_HAT_X to 0x10,
                MotionEvent.AXIS_HAT_Y to 0x11,
            )

        /**
         * The travel the app gives an axis in place of the kernel's, which Android does not report:
         * Android scales every axis to -1..1 or 0..1, and only how far it moved from rest matters.
         */
        fun travelOf(
            code: Int,
            min: Float,
        ): AxisRange =
            when {
                code in HATS -> HAT
                min < 0f -> CENTRED
                else -> ONE_WAY
            }

        fun rawValue(
            normalized: Float,
            code: Int,
        ): Int = if (code in HATS) normalized.roundToInt() else (normalized * FULL).roundToInt()

        /** The travel of every axis [device] reports, for working out what the daemon would write. */
        fun travelsOf(device: InputDevice): Map<Int, AxisRange> =
            GENERIC_AXES
                .mapNotNull { (axis, code) -> device.getMotionRange(axis)?.let { code to travelOf(code, it.min) } }
                .toMap()

        /** The Android device listed as [match], if it is connected. */
        fun deviceFor(match: PadMatch): InputDevice? =
            InputDevice
                .getDeviceIds()
                .asSequence()
                .mapNotNull { InputDevice.getDevice(it) }
                .firstOrNull(match::matches)
    }
}
