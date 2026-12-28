package com.odininputmirror.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import com.odininputmirror.domain.model.DockController

/**
 * The per-dock controller switch, kept so a process restart does not drop it. A switch from before a
 * reboot reads as none.
 */
class SessionChoiceStore internal constructor(
    private val prefs: SharedPreferences,
    private val bootCount: () -> Int,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
        {
            runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }
                .getOrDefault(UNKNOWN_BOOT)
        },
    )

    var choice: DockController?
        get() {
            val name = prefs.getString(KEY_CHOICE, null) ?: return null
            if (prefs.getInt(KEY_BOOT, UNKNOWN_BOOT) != bootCount()) return null
            return DockController.values().firstOrNull { it.name == name }
        }
        set(value) {
            if (value == choice) return
            prefs
                .edit()
                .putString(KEY_CHOICE, value?.name)
                .putInt(KEY_BOOT, bootCount())
                .apply()
        }

    private companion object {
        const val PREFS = "session_choice"
        const val KEY_CHOICE = "choice"
        const val KEY_BOOT = "boot_count"
        const val UNKNOWN_BOOT = -1
    }
}
