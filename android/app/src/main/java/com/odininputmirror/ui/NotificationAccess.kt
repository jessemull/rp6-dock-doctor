package com.odininputmirror.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.data.AppLog

internal enum class AppNotificationState { Allowed, NotGranted, TurnedOff }

internal fun readAppNotificationState(context: Context): AppNotificationState {
    val granted =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!granted) return AppNotificationState.NotGranted
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return AppNotificationState.TurnedOff
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel =
            context
                .getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
        if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return AppNotificationState.TurnedOff
    }
    return AppNotificationState.Allowed
}

/** Returns whether a settings page opened. */
internal fun openAppNotificationSettings(
    context: Context,
    logTag: String,
): Boolean {
    val appNotifications =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    val appDetails =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
    val opened =
        runCatching { context.startActivity(appNotifications) }
            .recoverCatching { context.startActivity(appDetails) }
    opened.onFailure { AppLog.w(logTag, "Could not open notification settings", it) }
    return opened.isSuccess
}
