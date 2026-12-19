package com.odininputmirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.odininputmirror.data.AppLog

/**
 * Starts the supervisor after boot and after this app is updated. An update kills the old process
 * without restarting it, which left a running daemon unsupervised and dock extras unrestored until
 * the app was next opened. The supervisor itself decides whether a dock is present.
 */
class InputMirrorBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        // No PServerBinder probe here: onReceive runs on the main thread, the probe blocks on a
        // binder transact, and a receiver that overruns its window is killed. The supervisor checks
        // on its own worker and stops itself when the service is missing.
        runCatching {
            val serviceIntent = Intent(context, InputMirrorSupervisorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }.onFailure { AppLog.w(TAG, "Could not start supervisor after $action", it) }
    }

    private companion object {
        const val TAG = "InputMirrorBootReceiver"
    }
}
