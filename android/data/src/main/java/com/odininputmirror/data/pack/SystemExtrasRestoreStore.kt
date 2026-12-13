package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack

/**
 * Captures prop/settings values before dock extras run so undock can restore them.
 */
internal object SystemExtrasRestoreStore {
    private val baselines = mutableMapOf<String, List<RestoredValue>>()

    fun captureUndockBaseline(shell: PrivilegedHookShell, extra: SystemExtraPack) {
        if (baselines.containsKey(extra.id)) return
        baselines[extra.id] = extra.undockActions.mapNotNull { action -> readBaseline(shell, action) }
    }

    fun restore(shell: PrivilegedHookShell, extra: SystemExtraPack) {
        val saved = baselines.remove(extra.id) ?: return
        saved.forEach { value ->
            when (value) {
                is RestoredValue.Setprop -> shell.setprop(value.key, value.value)
                is RestoredValue.Settings -> shell.settingsPut(value.permit, value.value)
            }
        }
    }

    fun clearAll() {
        baselines.clear()
    }

    private fun readBaseline(shell: PrivilegedHookShell, action: HookAction): RestoredValue? = when (action.type) {
        "setprop" -> {
            val key = action.key ?: return null
            RestoredValue.Setprop(key, shell.readSetprop(key))
        }
        "settings" -> {
            val ns = action.namespace ?: return null
            val key = action.key ?: return null
            val permit = SettingsPermit(ns, key)
            RestoredValue.Settings(permit, shell.readSettings(permit))
        }
        else -> null
    }

    private sealed interface RestoredValue {
        data class Setprop(val key: String, val value: String) : RestoredValue
        data class Settings(val permit: SettingsPermit, val value: String) : RestoredValue
    }
}