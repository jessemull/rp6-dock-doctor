package com.odininputmirror.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.data.AppLog

internal enum class AppNotificationState { Allowed, NotGranted, TurnedOff }

internal fun readAppNotificationState(context: Context): AppNotificationState {
    val granted =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!granted) return AppNotificationState.NotGranted
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return AppNotificationState.TurnedOff
    val channel =
        context
            .getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
    if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return AppNotificationState.TurnedOff
    return AppNotificationState.Allowed
}

/**
 * Ask for the notification permission, or open the app's notification settings when there is nothing
 * to ask. That includes Android denying without a dialog, which it does after two refusals. A first
 * request that ends the same way was a dialog the user dismissed.
 */
@Composable
internal fun rememberNotificationRequest(
    logTag: String,
    onAnswered: () -> Unit,
    onFailed: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var explainedBefore by remember { mutableStateOf(false) }
    var askedBefore by remember { mutableStateOf(false) }
    val asked = { context.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE) }
    val explains = {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
    }
    val openSettings = { if (!openAppNotificationSettings(context, logTag)) onFailed() }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (deniedWithoutAsking(granted, askedBefore, explainedBefore, explains())) openSettings()
            onAnswered()
        }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            explainedBefore = explains()
            askedBefore = asked().getBoolean(KEY_ASKED, false)
            asked().edit { putBoolean(KEY_ASKED, true) }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openSettings()
        }
    }
}

private const val ASKED_PREFS = "notification_request"
private const val KEY_ASKED = "asked"

// Android shows no dialog once it stops asking: refused, with no rationale either before or after.
internal fun deniedWithoutAsking(
    granted: Boolean,
    askedBefore: Boolean,
    explainedBefore: Boolean,
    explainsAfter: Boolean,
): Boolean = !granted && askedBefore && !explainedBefore && !explainsAfter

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
