package com.odininputmirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts the supervisor after boot and after this app is updated. An update kills the old process
 * without restarting it, which left a running daemon unsupervised and dock extras unrestored until
 * the app was next opened. The supervisor itself decides whether a dock is present.
 */
class InputMirrorBootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        // Both broadcasts are exempt from the background foreground-service start restriction.
        context.startSupervisor(TAG)
    }

    private companion object {
        const val TAG = "InputMirrorBootReceiver"
    }
}
