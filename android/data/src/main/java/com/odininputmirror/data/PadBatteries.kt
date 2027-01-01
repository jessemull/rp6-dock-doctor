package com.odininputmirror.data

import android.os.SystemClock
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What came of asking one controller for its battery level. */
sealed interface BatteryReading {
    data class Level(
        val percent: Int,
    ) : BatteryReading

    /** It reports none, however often it is asked. */
    data object None : BatteryReading

    /** It could not be asked: it is not on Bluetooth now, or Bluetooth cannot be used. */
    data object Unavailable : BatteryReading

    data class Failed(
        val why: String,
    ) : BatteryReading
}

/**
 * The battery levels of the connected controllers that report one, by stable id.
 *
 * A controller is asked when it connects, and again as its level gets old. One at a time, on a thread of
 * its own: [read] can take seconds, and nothing that forwards input may wait for it. One that did not
 * answer is asked once more, and then left alone until it connects again, so that a controller that
 * never answers does not keep Bluetooth busy during a game.
 */
class PadBatteries(
    private val read: (mac: String) -> BatteryReading,
    private val background: Executor = oneThread(),
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private class Pad(
        val mac: String,
    ) {
        var level: Int? = null
        var askedAtMs: Long? = null
        var asking = false
        var askAgain = false
        var failed = false
        var leftAlone = false

        fun isDue(
            nowMs: Long,
            maxAgeMs: Long?,
        ): Boolean {
            if (asking || leftAlone) return false
            val age = nowMs - (askedAtMs ?: return true)
            return (askAgain && age >= ASK_AGAIN_MS) || (maxAgeMs != null && age >= maxAgeMs)
        }
    }

    private var pads = emptyMap<String, Pad>()
    private var published = emptyMap<String, Int>()
    private val logged = mutableSetOf<String>()

    /** Told the levels now, and after every change, on whichever thread made it. */
    @set:Synchronized
    var listener: ((Map<String, Int>) -> Unit)? = null
        set(value) {
            field = value
            value?.invoke(published)
        }

    /**
     * The controllers connected now. New ones are asked and the level of one that is gone is forgotten;
     * with [keepFresh] the others are asked again every [KEEP_FRESH_MS].
     */
    @Synchronized
    fun connected(
        stableIds: List<String>,
        keepFresh: Boolean,
    ) {
        pads =
            stableIds
                .mapNotNull { id -> BondedGamepadReconnecter.macFromStableId(id)?.let { id to (pads[id] ?: Pad(it)) } }
                .toMap()
        publish()
        askDue(if (keepFresh) KEEP_FRESH_MS else null)
    }

    /** A screen that shows the levels has opened. */
    @Synchronized
    fun shown() = askDue(SHOWN_MS)

    private fun askDue(maxAgeMs: Long?) {
        val now = nowMs()
        for (pad in pads.values.filter { it.isDue(now, maxAgeMs) }) {
            pad.asking = true
            pad.askedAtMs = now
            background.execute {
                val reading = runCatching { read(pad.mac) }.getOrElse { BatteryReading.Failed(it.toString()) }
                answered(pad, reading)
            }
        }
    }

    @Synchronized
    private fun answered(
        pad: Pad,
        reading: BatteryReading,
    ) {
        pad.asking = false
        pad.level = (reading as? BatteryReading.Level)?.percent
        pad.leftAlone = reading == BatteryReading.None || (reading is BatteryReading.Failed && pad.failed)
        pad.failed = reading is BatteryReading.Failed
        pad.askAgain = pad.failed || reading == BatteryReading.Unavailable
        if (reading is BatteryReading.Failed && logged.add(pad.mac)) {
            AppLog.w(TAG, "Could not read a controller's battery: ${DiagnosticsReport.maskAddresses(reading.why)}")
        }
        publish()
    }

    private fun publish() {
        val levels = pads.mapNotNull { (id, pad) -> pad.level?.let { id to it } }.toMap()
        if (levels == published) return
        published = levels
        listener?.invoke(levels)
    }

    companion object {
        private const val TAG = "PadBatteries"
        const val KEEP_FRESH_MS = 600_000L
        const val SHOWN_MS = 60_000L
        const val ASK_AGAIN_MS = 60_000L
        private const val IDLE_THREAD_S = 10L

        private fun oneThread(): Executor =
            ThreadPoolExecutor(1, 1, IDLE_THREAD_S, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
                Thread(work, "pad-battery").apply { isDaemon = true }
            }.apply { allowCoreThreadTimeOut(true) }
    }
}
