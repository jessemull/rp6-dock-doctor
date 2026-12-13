package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.data.RUMBLE_COMMAND_PREFIX
import com.odininputmirror.domain.repository.MirrorProcessRepository

/**
 * Forwards rumble to grabbed external pads via the daemon control fifo.
 *
 * Game→built-in vibrator interception is firmware-dependent on RP6 (the built-in pad has no FF
 * channel; Android routes rumble to the handheld motor). Use [triggerTestRumble] from settings to
 * verify the EV_FF path on the real BT pad. Enabling [setEnabled] currently arms the test path and
 * records intent; full vibrator-state bridging can be layered later without changing the fifo API.
 */
class RumbleBridge(
    private val processRepository: MirrorProcessRepository,
) {
    private var strengthPercent = 100
    private var enabled = false

    fun setEnabled(enabled: Boolean, strengthPercent: Int) {
        this.enabled = enabled
        this.strengthPercent = strengthPercent.coerceIn(0, 100)
        AppLog.i(TAG, "RumbleBridge enabled=$enabled strength=$strengthPercent")
    }

    fun triggerTestRumble(
        slot: Int = 1,
        strong: Int = 65535,
        weak: Int = 0,
        durationMs: Int = 250,
        strengthPercent: Int = this.strengthPercent,
    ): Boolean {
        if (!enabled && strengthPercent <= 0) return false
        val scale = strengthPercent.coerceIn(0, 100) / 100f
        val cmd = "$RUMBLE_COMMAND_PREFIX $slot ${(strong * scale).toInt()} ${(weak * scale).toInt()} $durationMs"
        val delivered = processRepository.sendControlFifoCommand(cmd)
        if (delivered) HookEventLog.record("rumble test slot=$slot")
        return delivered
    }

    private companion object {
        const val TAG = "RumbleBridge"
    }
}
