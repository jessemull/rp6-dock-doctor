package com.odininputmirror.data.pack

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.HookAction

/**
 * Notices when the firmware changes a system setting because charging started. Docking to a powered dock
 * does that before the app sees the display, so by then the handheld's own value is no longer there to read.
 */
internal class ChargingWatch(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    // What the firmware writes when charging starts, by setting key.
    private var rewrites = emptyMap<String, String>()
    private val current = mutableMapOf<String, String?>()
    private val replaced = mutableMapOf<String, String>()
    private var charging = false
    private var startedAtMs = Long.MIN_VALUE

    /** How many times charging has changed a setting. */
    @get:Synchronized
    var rewriteCount = 0
        private set

    /** The handheld's own value of [key], given that it reads [value] now. */
    @Synchronized
    fun ownValue(
        key: String,
        value: String,
    ): String = replaced[key]?.takeIf { value == rewrites[key] } ?: value

    @Synchronized
    fun begin(
        expected: Map<String, String>,
        values: Map<String, String?>,
        isCharging: Boolean,
    ) {
        rewrites = expected
        current.putAll(values)
        charging = isCharging
    }

    @Synchronized
    fun onCharging(isCharging: Boolean) {
        if (isCharging && !charging) startedAtMs = clock()
        charging = isCharging
    }

    /** [key] changed to [value], whoever wrote it. */
    @Synchronized
    fun onValue(
        key: String,
        value: String?,
    ) {
        val before = current.put(key, value)
        if (before == value) return
        // Later than that it is the user, choosing in Retroid's settings what charging would have set.
        val byCharging = charging && startedAtMs != Long.MIN_VALUE && clock() - startedAtMs <= ANSWER_MS
        if (byCharging && before != null && value == rewrites[key]) {
            replaced[key] = before
            rewriteCount++
        } else {
            replaced.remove(key)
        }
    }

    /** Watch for [actions] for as long as the process lives. */
    fun start(
        context: Context,
        actions: List<HookAction>,
    ) {
        if (actions.isEmpty()) return
        val resolver = context.contentResolver
        val handler = Handler(Looper.getMainLooper())
        val battery = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

        fun read(key: String): String? =
            runCatching { Settings.System.getString(resolver, key) }
                .onFailure { AppLog.w(TAG, "Could not read $key", it) }
                .getOrNull()

        // Asked for here too: the firmware can answer the same broadcast before this app gets it.
        fun isCharging() = context.registerReceiver(null, battery).isCharging()
        val expected = actions.associate { it.key.orEmpty() to it.value.orEmpty() }
        begin(expected, expected.keys.associateWith(::read), isCharging())
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = onCharging(intent.isCharging())
            },
            battery,
        )
        expected.keys.forEach { key ->
            val observer =
                object : ContentObserver(handler) {
                    override fun onChange(
                        selfChange: Boolean,
                        uri: Uri?,
                    ) {
                        onCharging(isCharging())
                        onValue(key, read(key))
                    }
                }
            resolver.registerContentObserver(Settings.System.getUriFor(key), false, observer)
        }
    }

    private fun Intent?.isCharging(): Boolean {
        val status = this?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private companion object {
        const val TAG = "ChargingWatch"

        // The Pocket 6 answers within a tenth of a second.
        const val ANSWER_MS = 2_000L
    }
}
