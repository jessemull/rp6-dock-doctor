package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Captures prop/settings values before dock extras run so undock can restore them.
 * Baselines are file-backed so a process kill while docked still restores on the next undock.
 */
internal object SystemExtrasRestoreStore {
    private const val TAG = "SystemExtrasRestore"
    private val lock = Any()
    private val baselines = mutableMapOf<String, List<RestoredValue>>()
    private var storageFile: File? = null

    /** Bind durable storage and reload any baselines left from a previous process. */
    fun attach(file: File) {
        synchronized(lock) {
            storageFile = file
            baselines.clear()
            baselines.putAll(loadFromDisk(file))
        }
    }

    fun captureUndockBaseline(shell: PrivilegedHookShell, extra: SystemExtraPack, device: DevicePack) {
        synchronized(lock) {
            if (baselines.containsKey(extra.id)) return
            // Capture every key dockActions will write so undock restore can put the user's values back.
            // Also include undockActions keys for older packs that only listed restore keys there.
            // An empty, unset, or failed read still records a sentinel: otherwise undock skips the
            // extra entirely and the dock write (gamepad_takeover=1, for example) sticks.
            val actions = (extra.dockActions + extra.undockActions).distinctBy { actionKey(it) }
            val captured = actions.mapNotNull { action -> readBaseline(shell, extra, action, device) }
            if (captured.isEmpty()) return
            baselines[extra.id] = captured
            persistLocked()
        }
    }

    fun restore(shell: PrivilegedHookShell, device: DevicePack, extraId: String) {
        val saved = synchronized(lock) { baselines[extraId]?.toList() } ?: return
        if (!applyRestored(shell, device, extraId, saved)) {
            AppLog.w(TAG, "Restore incomplete; keeping baseline for $extraId")
            return
        }
        synchronized(lock) {
            if (baselines[extraId] == saved) {
                baselines.remove(extraId)
                persistLocked()
            }
        }
    }

    /** Restore every captured extra, ignoring current toggle state. */
    fun restoreAll(shell: PrivilegedHookShell, device: DevicePack) {
        val snapshot = synchronized(lock) { baselines.mapValues { it.value.toList() } }
        if (snapshot.isEmpty()) return
        val succeeded = mutableListOf<String>()
        snapshot.forEach { (extraId, saved) ->
            if (applyRestored(shell, device, extraId, saved)) {
                succeeded += extraId
            } else {
                AppLog.w(TAG, "Restore incomplete; keeping baseline for $extraId")
            }
        }
        if (succeeded.isEmpty()) return
        synchronized(lock) {
            var removed = false
            for (extraId in succeeded) {
                if (baselines[extraId] == snapshot[extraId]) {
                    baselines.remove(extraId)
                    removed = true
                }
            }
            if (removed) persistLocked()
        }
    }

    fun clearAll() {
        synchronized(lock) {
            baselines.clear()
            persistLocked()
        }
    }

    fun trackedExtraIds(): Set<String> = synchronized(lock) { baselines.keys.toSet() }

    /** False when any write failed, so the caller keeps the baseline and can try again. */
    private fun applyRestored(
        shell: PrivilegedHookShell,
        device: DevicePack,
        extraId: String,
        saved: List<RestoredValue>,
    ): Boolean {
        var ok = true
        saved.forEach { value ->
            val wrote = when (value) {
                is RestoredValue.Setprop ->
                    shell.setprop(value.key, value.value, device.permittedSetprops)
                is RestoredValue.Settings ->
                    shell.settingsPut(value.permit, value.value, device.permittedSettings)
                is RestoredValue.DeleteSetting ->
                    shell.settingsDelete(value.permit, device.permittedSettings)
            }
            if (!wrote) {
                ok = false
                AppLog.w(TAG, "SKIP restore failed: $value ($extraId)")
            }
        }
        return ok
    }

    private fun actionKey(action: HookAction): String =
        "${action.type}:${action.namespace.orEmpty()}:${action.key.orEmpty()}"

    private fun readBaseline(
        shell: PrivilegedHookShell,
        extra: SystemExtraPack,
        action: HookAction,
        device: DevicePack,
    ): RestoredValue? {
        when (action.type) {
            "setprop" -> {
                val key = action.key ?: return null
                if (key !in device.permittedSetprops) return null
                val raw = shell.readSetprop(key)
                if (raw.isNotEmpty()) return RestoredValue.Setprop(key, raw)
                // getprop of an unset property is "" — the same signal as a failed PServer read.
                // Either way the dock write must be undone: prefer the pack's undock value, else clear.
                val fallback = undockValue(extra, action) ?: ""
                AppLog.w(TAG, "Baseline setprop empty for $key; restore sentinel '$fallback'")
                return RestoredValue.Setprop(key, fallback)
            }
            "settings" -> {
                val ns = action.namespace ?: return null
                val key = action.key ?: return null
                val permit = SettingsPermit(ns, key)
                if (permit !in device.permittedSettings) return null
                return when (val read = shell.readSettings(permit)) {
                    is SettingsRead.Value -> RestoredValue.Settings(permit, read.value)
                    SettingsRead.Unset, SettingsRead.Failed -> settingsSentinel(extra, action, permit, read)
                }
            }
            else -> return null
        }
    }

    private fun settingsSentinel(
        extra: SystemExtraPack,
        action: HookAction,
        permit: SettingsPermit,
        read: SettingsRead,
    ): RestoredValue {
        val fallback = undockValue(extra, action)
        val why = if (read is SettingsRead.Failed) "failed" else "unset"
        return if (fallback != null) {
            AppLog.w(TAG, "Baseline settings $why for ${permit.namespace}/${permit.key}; restore pack default")
            RestoredValue.Settings(permit, fallback)
        } else {
            AppLog.w(TAG, "Baseline settings $why for ${permit.namespace}/${permit.key}; restore by delete")
            RestoredValue.DeleteSetting(permit)
        }
    }

    private fun undockValue(extra: SystemExtraPack, action: HookAction): String? =
        extra.undockActions.firstOrNull { actionKey(it) == actionKey(action) }?.value

    private fun persistLocked() {
        val file = storageFile ?: return
        runCatching {
            val root = JSONObject()
            val extras = JSONObject()
            baselines.forEach { (id, values) ->
                val arr = JSONArray()
                values.forEach { value ->
                    arr.put(
                        when (value) {
                            is RestoredValue.Setprop -> JSONObject()
                                .put("kind", "setprop")
                                .put("key", value.key)
                                .put("value", value.value)
                            is RestoredValue.Settings -> JSONObject()
                                .put("kind", "settings")
                                .put("namespace", value.permit.namespace)
                                .put("key", value.permit.key)
                                .put("value", value.value)
                            is RestoredValue.DeleteSetting -> JSONObject()
                                .put("kind", "settings-delete")
                                .put("namespace", value.permit.namespace)
                                .put("key", value.permit.key)
                        },
                    )
                }
                extras.put(id, arr)
            }
            root.put("extras", extras)
            val tmp = File(file.absolutePath + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure { AppLog.w(TAG, "Could not persist system-extra baselines", it) }
    }

    private fun loadFromDisk(file: File): Map<String, List<RestoredValue>> {
        if (!file.exists() || file.length() == 0L) return emptyMap()
        return runCatching {
            val root = JSONObject(file.readText())
            val extras = root.optJSONObject("extras") ?: return emptyMap()
            val loaded = mutableMapOf<String, List<RestoredValue>>()
            extras.keys().forEach { id ->
                val arr = extras.optJSONArray(id) ?: return@forEach
                val values = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        when (obj.optString("kind")) {
                            "setprop" -> {
                                val key = obj.optString("key")
                                val value = obj.optString("value")
                                if (key.isNotBlank()) add(RestoredValue.Setprop(key, value))
                            }
                            "settings" -> {
                                val ns = obj.optString("namespace")
                                val key = obj.optString("key")
                                val value = obj.optString("value")
                                if (ns.isNotBlank() && key.isNotBlank()) {
                                    add(RestoredValue.Settings(SettingsPermit(ns, key), value))
                                }
                            }
                            "settings-delete" -> {
                                val ns = obj.optString("namespace")
                                val key = obj.optString("key")
                                if (ns.isNotBlank() && key.isNotBlank()) {
                                    add(RestoredValue.DeleteSetting(SettingsPermit(ns, key)))
                                }
                            }
                        }
                    }
                }
                if (values.isNotEmpty()) loaded[id] = values
            }
            loaded
        }.onFailure { AppLog.w(TAG, "Could not load system-extra baselines", it) }
            .getOrDefault(emptyMap())
    }

    private sealed interface RestoredValue {
        data class Setprop(val key: String, val value: String) : RestoredValue
        data class Settings(val permit: SettingsPermit, val value: String) : RestoredValue
        data class DeleteSetting(val permit: SettingsPermit) : RestoredValue
    }
}
