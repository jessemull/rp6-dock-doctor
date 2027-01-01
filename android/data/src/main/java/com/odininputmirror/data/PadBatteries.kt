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

/** What is known of a connected controller's battery: [percent] is null when it has no level to show. */
data class PadBattery(
    val percent: Int?,
)

/**
 * The batteries of the connected controllers by stable id. One that is still being asked for the first
 * time is left out, so that nothing says it has no level before that is known.
 *
 * A controller is asked when it connects, and again as its level gets old. One at a time, on a thread of
 * its own: [read] can take seconds, and nothing that forwards input may wait for it. One that did not
 * answer is asked once more, and then left alone until it connects again, so that a controller that
 * never answers does not keep Bluetooth busy during a game. One that cannot be asked, such as one in use
 * by cable, is checked every minute: that reaches no controller, and it may be back on Bluetooth.
 */
class PadBatteries(
    private val read: (mac: String) -> BatteryReading,
    private val background: Executor = oneThread(),
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private class Pad(
        val mac: String,
    ) {
        var battery: PadBattery? = null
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

    // They have no Bluetooth address to ask at, as by cable.
    private var cannotBeAsked = emptyList<String>()
    private var published = emptyMap<String, PadBattery>()
    private val logged = mutableSetOf<String>()

    // Nobody has looked at the controllers since the last look, so any of them may have come and gone.
    private var unseen = false

    /** Told the batteries now, and after every change, on whichever thread made it. */
    @set:Synchronized
    var listener: ((Map<String, PadBattery>) -> Unit)? = null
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
        val known = if (unseen) pads.mapValues { (_, pad) -> afresh(pad) } else pads
        unseen = false
        pads =
            stableIds
                .mapNotNull { id -> BondedGamepadReconnecter.macFromStableId(id)?.let { id to (known[id] ?: Pad(it)) } }
                .toMap()
        cannotBeAsked = stableIds - pads.keys
        publish()
        askDue(if (keepFresh) KEEP_FRESH_MS else null)
    }

    /** The controllers are not being looked at, so one that is there at the next look may have reconnected. */
    @Synchronized
    fun notLooking() {
        unseen = true
    }

    /** [pad] as if it had just connected, with its level kept only while that is still fresh. */
    private fun afresh(pad: Pad): Pad {
        val asked = pad.askedAtMs
        if (pad.asking || asked == null) return pad
        return Pad(pad.mac).apply {
            val isLevel = pad.battery?.percent != null
            val isFresh = nowMs() - asked < KEEP_FRESH_MS
            if (isFresh || !isLevel) battery = pad.battery
            if (isFresh && isLevel) askedAtMs = asked
        }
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
                val from = nowMs()
                val reading = runCatching { read(pad.mac) }.getOrElse { BatteryReading.Failed(it.toString()) }
                answered(pad, reading, tookMs = nowMs() - from)
            }
        }
    }

    @Synchronized
    private fun answered(
        pad: Pad,
        reading: BatteryReading,
        tookMs: Long,
    ) {
        pad.asking = false
        pad.battery = PadBattery((reading as? BatteryReading.Level)?.percent)
        pad.leftAlone = reading == BatteryReading.None || (reading is BatteryReading.Failed && pad.failed)
        // Not being able to ask says nothing about whether it answers.
        if (reading != BatteryReading.Unavailable) pad.failed = reading is BatteryReading.Failed
        pad.askAgain = reading is BatteryReading.Failed || reading == BatteryReading.Unavailable
        log(pad, reading, tookMs)
        publish()
    }

    private fun log(
        pad: Pad,
        reading: BatteryReading,
        tookMs: Long,
    ) {
        when (reading) {
            is BatteryReading.Level -> AppLog.i(TAG, "Read a controller's battery in $tookMs ms")
            BatteryReading.None -> AppLog.i(TAG, "A controller reports no battery")
            BatteryReading.Unavailable -> Unit
            is BatteryReading.Failed ->
                if (logged.add(pad.mac)) {
                    val why = DiagnosticsReport.maskAddresses(reading.why)
                    AppLog.w(TAG, "Could not read a controller's battery in $tookMs ms: $why")
                }
        }
    }

    private fun publish() {
        val batteries =
            pads.mapNotNull { (id, pad) -> pad.battery?.let { id to it } }.toMap() +
                cannotBeAsked.associateWith { PadBattery(null) }
        if (batteries == published) return
        published = batteries
        listener?.invoke(batteries)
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
