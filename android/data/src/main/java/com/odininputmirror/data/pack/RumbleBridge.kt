package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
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

    fun setEnabled(
        enabled: Boolean,
        strengthPercent: Int,
    ) {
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
    ): Result {
        if (!enabled && strengthPercent <= 0) return Result.Disabled
        val handshake = processRepository.daemonHandshake() ?: return Result.NotRunning
        // The daemon only acts on commands it advertised; anything else would be logged and dropped.
        if (!handshake.supportsRumble) return Result.Unsupported
        val scale = strengthPercent.coerceIn(0, 100) / 100f
        val delivered = processRepository.sendRumble(slot, (strong * scale).toInt(), (weak * scale).toInt(), durationMs)
        if (!delivered) return Result.NotDelivered
        HookEventLog.record("rumble test slot=$slot")
        return Result.Sent
    }

    enum class Result { Sent, Disabled, NotRunning, Unsupported, NotDelivered }

    private companion object {
        const val TAG = "RumbleBridge"
    }
}
