package com.odininputmirror.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import com.odininputmirror.R
import com.odininputmirror.Rp6DockDoctorTileService
import com.odininputmirror.data.AppLog

/** Android 13 added the system prompt that adds a tile in one tap; older releases have no such call. */
internal val canAskToAddTile: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Show the system "Add tile to Quick Settings?" prompt. [onAnswer] gets true when the tile is
 * added or was already there. Some firmware has no prompt; that comes back as false.
 */
internal fun askToAddTile(
    context: Context,
    onAnswer: (Boolean) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        onAnswer(false)
        return
    }
    val statusBar = context.getSystemService(StatusBarManager::class.java)
    if (statusBar == null) {
        onAnswer(false)
        return
    }
    runCatching {
        statusBar.requestAddTileService(
            ComponentName(context, Rp6DockDoctorTileService::class.java),
            context.getString(R.string.qs_tile_label),
            Icon.createWithResource(context, R.drawable.ic_stat_mirror),
            context.mainExecutor,
        ) { result ->
            val added =
                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                    result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            if (!added) AppLog.w("QuickSettingsTile", "The tile was not added, result $result")
            onAnswer(added)
        }
    }.onFailure {
        AppLog.w("QuickSettingsTile", "Could not ask to add the tile", it)
        onAnswer(false)
    }
}
