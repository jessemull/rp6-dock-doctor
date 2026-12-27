package com.odininputmirror.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Debug builds only: runs a command through the app's own [PServerShell] for
 * `scripts/device-check.sh`, which cannot reach PServer from `adb shell`. Guarded by
 * android.permission.DUMP, which adb's shell holds; an installed app holds it only if someone
 * grants it over adb (`pm grant`).
 *
 * Extras: `id` (echoed back), `mode` (`exec`, `first` or `read`), `cmd`, and `n` (repeat count).
 * Logs one `RESULT <id> <i> <output>` line per run, under the [TAG] tag.
 */
class DeviceCheckReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val id = intent.getStringExtra("id") ?: "-"
        val mode = intent.getStringExtra("mode") ?: "read"
        val cmd = intent.getStringExtra("cmd") ?: return
        val runs = intent.getIntExtra("n", 1).coerceIn(1, 50)
        val pending = goAsync()
        Thread {
            try {
                val shell = PServerShell(context)
                repeat(runs) { i ->
                    val startNs = System.nanoTime()
                    val out =
                        when (mode) {
                            "exec" -> shell.exec(cmd).toString()
                            "first" -> shell.readFirstLine(cmd)
                            else -> shell.read(cmd)
                        }
                    Log.i(TAG, "TIME $id $i ${(System.nanoTime() - startNs) / 1_000_000}ms")
                    Log.i(TAG, "RESULT $id $i ${DiagnosticsReport.maskAddresses(out).trim().replace('\n', '|')}")
                }
                Log.i(TAG, "DONE $id")
            } finally {
                pending.finish()
            }
        }.start()
    }

    private companion object {
        const val TAG = "DeviceCheck"
    }
}
