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
            val actions = (extra.dockActions + extra.undockActions).distinctBy { actionKey(it) }
            val captured = actions.mapNotNull { action -> readBaseline(shell, action, device) }
            baselines[extra.id] = captured
            persistLocked()
        }
    }

    fun restore(shell: PrivilegedHookShell, device: DevicePack, extraId: String) {
        val saved = synchronized(lock) {
            baselines.remove(extraId).also { persistLocked() }
        } ?: return
        applyRestored(shell, device, extraId, saved)
    }

    /** Restore every captured extra, ignoring current toggle state. */
    fun restoreAll(shell: PrivilegedHookShell, device: DevicePack) {
        val snapshot = synchronized(lock) {
            baselines.toMap().also {
                baselines.clear()
                persistLocked()
            }
        }
        snapshot.forEach { (extraId, saved) ->
            applyRestored(shell, device, extraId, saved)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            baselines.clear()
            persistLocked()
        }
    }

    fun trackedExtraIds(): Set<String> = synchronized(lock) { baselines.keys.toSet() }

    private fun applyRestored(
        shell: PrivilegedHookShell,
        device: DevicePack,
        extraId: String,
        saved: List<RestoredValue>,
    ) {
        saved.forEach { value ->
            when (value) {
                is RestoredValue.Setprop -> {
                    if (value.key !in device.permittedSetprops) {
                        AppLog.w(TAG, "SKIP restore setprop not permitted: ${value.key} ($extraId)")
                        return@forEach
                    }
                    shell.setprop(value.key, value.value)
                }
                is RestoredValue.Settings -> {
                    if (value.permit !in device.permittedSettings) {
                        AppLog.w(TAG, "SKIP restore settings not permitted: ${value.permit} ($extraId)")
                        return@forEach
                    }
                    shell.settingsPut(value.permit, value.value)
                }
            }
        }
    }

    private fun actionKey(action: HookAction): String =
        "${action.type}:${action.namespace.orEmpty()}:${action.key.orEmpty()}"

    private fun readBaseline(
        shell: PrivilegedHookShell,
        action: HookAction,
        device: DevicePack,
    ): RestoredValue? {
        when (action.type) {
            "setprop" -> {
                val key = action.key ?: return null
                if (key !in device.permittedSetprops) return null
                val raw = shell.readSetprop(key)
                // PServer returns "" on a failed transact; do not treat that as a real baseline.
                if (raw.isEmpty()) {
                    AppLog.w(TAG, "Baseline setprop read failed or empty: $key")
                    return null
                }
                return RestoredValue.Setprop(key, raw)
            }
            "settings" -> {
                val ns = action.namespace ?: return null
                val key = action.key ?: return null
                val permit = SettingsPermit(ns, key)
                if (permit !in device.permittedSettings) return null
                val raw = shell.readSettings(permit)
                // `settings get` prints the literal "null" for an unset key; a failed read is "".
                if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) {
                    AppLog.w(TAG, "Baseline settings unset or unreadable: $ns/$key")
                    return null
                }
                return RestoredValue.Settings(permit, raw)
            }
            else -> return null
        }
    }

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
    }
}
