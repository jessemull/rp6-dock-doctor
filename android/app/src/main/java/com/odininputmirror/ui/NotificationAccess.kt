package com.odininputmirror.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.data.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/** Whether notifications are on, read each time the app comes up, since it is changed in Android. */
@Composable
internal fun rememberAppNotificationState(
    read: (Context) -> AppNotificationState = ::readAppNotificationState,
): State<AppNotificationState?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<AppNotificationState?>(null) }
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // Told of the resume it is already in, too, so that is the first read.
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) resumes++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resumes) {
        if (resumes > 0) state.value = withContext(Dispatchers.IO) { read(context) }
    }
    return state
}

/**
 * Turn notifications on or off in Android's own settings for the app, the same page whether or not
 * the permission was ever granted. Android's permission prompt is not used: a controller cannot work
 * it. Screens read the state again when they resume.
 */
@Composable
internal fun rememberNotificationSettings(
    logTag: String,
    onFailed: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    return { if (!openAppNotificationSettings(context, logTag)) onFailed() }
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
