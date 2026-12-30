package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.protocol.RestoreEntry
import com.odininputmirror.protocol.RestorePlan
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * Captures prop/settings values before dock extras run so undock can restore them.
 * Baselines are file-backed so a process kill while docked still restores on the next undock.
 *
 * One per process, owned by the graph: every hook orchestrator shares it, so a restore run by one
 * is seen by the others. Baselines left by a previous process are loaded on construction; a file
 * that cannot be parsed is moved aside, never overwritten, and reported by [loadProblem].
 */
internal class SystemExtrasRestoreStore(
    private val storageFile: File,
    // The copy `input_mirror --keeper` watches. In the app's own directory: only the app and root
    // can write it, so the root keeper never replays anything another app could have planted.
    private val restorePlanFile: File? = null,
    private val flushFolder: (File) -> Unit = ::flushToDisk,
) {
    private val lock = Any()

    // Held across device writes and restores; [lock] only guards the in-memory and on-disk baselines.
    private val deviceLock = Any()
    private val baselines = mutableMapOf<String, List<RestoredValue>>()
    private var loadProblem: BaselineProblem? = null

    // Set when the file on disk must be kept as it is, so nothing is written over it: it is from a newer
    // app, or it could not be parsed or moved aside.
    private var frozen = false
    private var stampVersion = false

    // A restore that succeeded but could not be saved: the file still lists what has been put back.
    private var unsaved = false

    init {
        synchronized(lock) {
            baselines.putAll(loadFromDisk(storageFile))
            // A file from before the version field reads as version 1, and is rewritten with it once.
            // After a failed load the plan is left alone: it may hold the only copy of the old values.
            if (stampVersion) {
                persistLocked()
            } else if (loadProblem == null && (baselines.isNotEmpty() || restorePlanFile?.exists() == true)) {
                // With nothing saved and no plan, none is created: after Clear storage a keeper still
                // running holds the old values, and would take an empty plan in their place.
                writeRestorePlanLocked()
            }
        }
    }

    /** Why the baselines file could not be loaded, or null when it loaded (or did not exist). */
    fun loadProblem(): BaselineProblem? = synchronized(lock) { loadProblem }

    /** Run [block] with no restore running until it returns. */
    fun <T> exclusive(block: () -> T): T = synchronized(deviceLock, block)

    /**
     * Record the values [extra]'s dock actions will overwrite. Returns false when one could not be
     * read, after a second try, or the baseline could not be saved; the caller must then skip the dock
     * write, since nothing could undo it.
     */
    fun captureUndockBaseline(
        shell: PrivilegedHookShell,
        extra: SystemExtraPack,
        device: DevicePack,
    ): Boolean {
        synchronized(lock) {
            if (baselines.containsKey(extra.id)) return true
            // Capture every key dockActions will write so undock restore can put the user's values back.
            // Also include undockActions keys for older packs that only listed restore keys there.
            val actions = (extra.dockActions + extra.undockActions).distinctBy { actionKey(it) }
            val captured =
                actions.mapNotNull { action ->
                    when (val read = readBaseline(shell, extra, action, device)) {
                        is BaselineRead.Saved -> read.value
                        BaselineRead.NotWritten -> null
                        BaselineRead.Failed -> {
                            AppLog.w(TAG, "Could not read ${actionKey(action)}; ${extra.id} dock write skipped")
                            return false
                        }
                    }
                }
            if (captured.isEmpty()) return true
            baselines[extra.id] = captured
            if (persistLocked()) return true
            baselines.remove(extra.id)
            AppLog.w(TAG, "Baseline for ${extra.id} not saved; dock write skipped")
            return false
        }
    }

    /**
     * Restore every captured extra, ignoring current toggle state. Each write uses the permit
     * recorded with its baseline, so a missing device pack, or one that no longer permits a key,
     * does not leave dock extras applied.
     */
    fun restoreAll(shell: PrivilegedHookShell) =
        exclusive {
            val snapshot = synchronized(lock) { baselines.mapValues { it.value.toList() } }
            val succeeded =
                snapshot.keys.filter { extraId ->
                    applyRestored(shell, extraId, snapshot.getValue(extraId)).also { restored ->
                        if (!restored) AppLog.w(TAG, "Restore incomplete; keeping baseline for $extraId")
                    }
                }
            if (succeeded.isNotEmpty()) {
                synchronized(lock) {
                    succeeded.forEach { baselines.remove(it) }
                    if (!persistLocked()) forgetSavedLocked()
                }
            }
        }

    /** Write again what a restore could not save. A no-op when the file is up to date. */
    fun retryUnsaved() =
        synchronized(lock) {
            if (unsaved) persistLocked()
        }

    // Best effort, so that a restart or the keeper does not replay values over ones set since. Both
    // steps can succeed on a full disk: the plan is tiny, and deleting needs no space.
    private fun forgetSavedLocked() {
        unsaved = true
        writeRestorePlanLocked()
        if (baselines.isEmpty() && !storageFile.delete()) {
            AppLog.w(TAG, "Could not delete the restored baselines")
        }
    }

    fun trackedExtraIds(): Set<String> = synchronized(lock) { baselines.keys.toSet() }

    /**
     * False when any write failed or did not read back as the saved value, so the caller keeps
     * the baseline and can try again. PServer reports no exit status, so the read-back is the only
     * evidence a restore took effect.
     */
    private fun applyRestored(
        shell: PrivilegedHookShell,
        extraId: String,
        saved: List<RestoredValue>,
    ): Boolean {
        var ok = true
        saved.forEach { value ->
            val wrote =
                when (value) {
                    is RestoredValue.Setprop -> shell.setprop(value.key, value.value, setOf(value.key))
                    is RestoredValue.Settings -> shell.settingsPut(value.permit, value.value, setOf(value.permit))
                    is RestoredValue.DeleteSetting -> shell.settingsDelete(value.permit, setOf(value.permit))
                }
            if (!wrote) {
                ok = false
                AppLog.w(TAG, "SKIP restore failed: $value ($extraId)")
            } else if (!readsBack(shell, value)) {
                ok = false
                AppLog.w(TAG, "Restore did not read back: $value ($extraId)")
            }
        }
        return ok
    }

    private fun readsBack(
        shell: PrivilegedHookShell,
        value: RestoredValue,
    ): Boolean =
        when (value) {
            is RestoredValue.Setprop ->
                when (val read = shell.readSetprop(value.key)) {
                    is SetpropRead.Value -> read.value == value.value
                    SetpropRead.Unset -> value.value.isEmpty()
                    SetpropRead.Failed -> false
                }
            is RestoredValue.Settings ->
                (shell.readSettings(value.permit) as? SettingsRead.Value)?.value == value.value
            is RestoredValue.DeleteSetting -> shell.readSettings(value.permit) == SettingsRead.Unset
        }

    private fun actionKey(action: HookAction): String =
        "${action.type}:${action.namespace.orEmpty()}:${action.key.orEmpty()}"

    /** What a dock action's own key held before it. */
    private sealed interface BaselineRead {
        data class Saved(
            val value: RestoredValue,
        ) : BaselineRead

        /** The action writes nothing this device permits. */
        data object NotWritten : BaselineRead

        data object Failed : BaselineRead
    }

    private fun readBaseline(
        shell: PrivilegedHookShell,
        extra: SystemExtraPack,
        action: HookAction,
        device: DevicePack,
    ): BaselineRead {
        when (action.type) {
            "setprop" -> {
                val key = action.key ?: return BaselineRead.NotWritten
                if (key !in device.permittedSetprops) return BaselineRead.NotWritten
                val read = shell.readSetprop(key).takeIf { it != SetpropRead.Failed } ?: shell.readSetprop(key)
                return when (read) {
                    is SetpropRead.Value -> BaselineRead.Saved(RestoredValue.Setprop(key, read.value))
                    // An unset property is put back as empty, which reads back as unset.
                    SetpropRead.Unset -> BaselineRead.Saved(RestoredValue.Setprop(key, ""))
                    SetpropRead.Failed -> BaselineRead.Failed
                }
            }
            "settings" -> {
                val ns = action.namespace ?: return BaselineRead.NotWritten
                val key = action.key ?: return BaselineRead.NotWritten
                val permit = SettingsPermit(ns, key)
                if (permit !in device.permittedSettings) return BaselineRead.NotWritten
                val read = shell.readSettings(permit).takeIf { it != SettingsRead.Failed } ?: shell.readSettings(permit)
                return when (read) {
                    is SettingsRead.Value -> BaselineRead.Saved(RestoredValue.Settings(permit, read.value))
                    SettingsRead.Unset -> BaselineRead.Saved(settingsSentinel(extra, action, permit))
                    SettingsRead.Failed -> BaselineRead.Failed
                }
            }
            else -> return BaselineRead.NotWritten
        }
    }

    private fun settingsSentinel(
        extra: SystemExtraPack,
        action: HookAction,
        permit: SettingsPermit,
    ): RestoredValue {
        val fallback = undockValue(extra, action)
        return if (fallback != null) {
            AppLog.w(TAG, "Baseline settings unset for ${permit.namespace}/${permit.key}; restore pack default")
            RestoredValue.Settings(permit, fallback)
        } else {
            AppLog.w(TAG, "Baseline settings unset for ${permit.namespace}/${permit.key}; restore by delete")
            RestoredValue.DeleteSetting(permit)
        }
    }

    private fun undockValue(
        extra: SystemExtraPack,
        action: HookAction,
    ): String? = extra.undockActions.firstOrNull { actionKey(it) == actionKey(action) }?.value

    /** Write the baselines durably. False when they are not safely on disk. */
    private fun persistLocked(): Boolean {
        val file = storageFile
        if (frozen) return false
        return runCatching {
            val root = JSONObject().put("version", BASELINES_VERSION)
            val extras = JSONObject()
            baselines.forEach { (id, values) ->
                val arr = JSONArray()
                values.forEach { value ->
                    arr.put(
                        when (value) {
                            is RestoredValue.Setprop ->
                                JSONObject()
                                    .put("kind", "setprop")
                                    .put("key", value.key)
                                    .put("value", value.value)
                            is RestoredValue.Settings ->
                                JSONObject()
                                    .put("kind", "settings")
                                    .put("namespace", value.permit.namespace)
                                    .put("key", value.permit.key)
                                    .put("value", value.value)
                            is RestoredValue.DeleteSetting ->
                                JSONObject()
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
            FileOutputStream(tmp).use { out ->
                out.write(root.toString().toByteArray())
                out.fd.sync()
            }
            check(tmp.renameTo(file)) { "rename ${tmp.name} -> ${file.name} failed" }
            keepRename(file)
            unsaved = false
            writeRestorePlanLocked()
            true
        }.onFailure { AppLog.w(TAG, "Could not persist system-extra baselines", it) }
            .getOrDefault(false)
    }

    // The file's bytes are already on disk; this puts its new name there too, so a power cut cannot
    // leave the old file or none. Best effort: the save itself has worked.
    private fun keepRename(file: File) {
        runCatching { flushFolder(file.absoluteFile.parentFile!!) }
            .onFailure { AppLog.w(TAG, "Could not flush the folder of ${file.name}", it) }
    }

    // Best effort: the keeper is a backstop for an uninstall, and the app's own restore does not
    // depend on it. Never deleted, only emptied: a missing file is how the keeper knows the app is gone.
    private fun writeRestorePlanLocked() {
        val file = restorePlanFile ?: return
        if (frozen) return
        val entries =
            baselines.values.flatten().map { value ->
                when (value) {
                    is RestoredValue.Setprop -> RestoreEntry.Setprop(value.key, value.value)
                    is RestoredValue.Settings ->
                        RestoreEntry.SettingsPut(value.permit.namespace, value.permit.key, value.value)
                    is RestoredValue.DeleteSetting ->
                        RestoreEntry.SettingsDelete(value.permit.namespace, value.permit.key)
                }
            }
        entries.filterNot { it.isValid }.forEach {
            AppLog.w(TAG, "Not in the uninstall restore plan (the daemon would refuse it): ${it.line}")
        }
        val plan = RestorePlan(entries)
        plan.overCap.forEach {
            AppLog.w(TAG, "Not in the uninstall restore plan (over its entry limit): ${it.line}")
        }
        runCatching {
            val tmp = File(file.absolutePath + ".tmp")
            FileOutputStream(tmp).use { out ->
                out.write(plan.encode().toByteArray())
                out.fd.sync()
            }
            check(tmp.renameTo(file)) { "rename ${tmp.name} -> ${file.name} failed" }
            keepRename(file)
        }.onFailure { AppLog.w(TAG, "Could not write the uninstall restore plan", it) }
    }

    private fun loadFromDisk(file: File): Map<String, List<RestoredValue>> {
        if (!file.exists() || file.length() == 0L) return emptyMap()
        val text = runCatching { file.readText() }.getOrNull()
        val version = text?.let { runCatching { JSONObject(it).optInt("version", 0) }.getOrNull() }
        if (version != null && version > BASELINES_VERSION) {
            frozen = true
            loadProblem = BaselineProblem.NewerVersion(version)
            AppLog.w(TAG, "Baselines file is version $version, newer than $BASELINES_VERSION; leaving it alone")
            HookEventLog.record("SKIP baselines version $version is newer than this build")
            return emptyMap()
        }
        return runCatching { parse(checkNotNull(text) { "unreadable" }) }
            .onSuccess { stampVersion = version == 0 }
            .onFailure { failure ->
                val kept = File(file.absolutePath + ".corrupt-${System.currentTimeMillis()}")
                val moved = file.renameTo(kept)
                // Still in place, so the next write would destroy it.
                if (!moved) frozen = true
                keepRestorePlan()
                loadProblem = BaselineProblem.Unreadable(kept.name.takeIf { moved })
                AppLog.w(TAG, "Could not load system-extra baselines", failure)
                HookEventLog.record("FAIL baselines unreadable${if (moved) ", kept ${kept.name}" else ""}")
            }.getOrDefault(emptyMap())
    }

    // A later capture writes a new plan over this one.
    private fun keepRestorePlan() {
        val plan = restorePlanFile?.takeIf { it.exists() } ?: return
        runCatching { plan.copyTo(File("${plan.absolutePath}.kept-${System.currentTimeMillis()}")) }
            .onFailure { AppLog.w(TAG, "Could not keep a copy of the restore plan", it) }
    }

    private fun parse(text: String): Map<String, List<RestoredValue>> {
        val root = JSONObject(text)
        val extras = root.getJSONObject("extras")
        val loaded = mutableMapOf<String, List<RestoredValue>>()
        extras.keys().forEach { id ->
            val arr = extras.getJSONArray(id)
            val values =
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        when (val kind = obj.optString("kind")) {
                            "setprop" -> {
                                val key = obj.getString("key")
                                require(key.isNotBlank()) { "blank setprop key in $id" }
                                add(RestoredValue.Setprop(key, obj.getString("value")))
                            }
                            "settings" ->
                                add(
                                    RestoredValue.Settings(permitOf(obj, id), obj.getString("value")),
                                )
                            "settings-delete" -> add(RestoredValue.DeleteSetting(permitOf(obj, id)))
                            else -> throw IllegalArgumentException("unknown baseline kind '$kind' in $id")
                        }
                    }
                }
            if (values.isNotEmpty()) loaded[id] = values
        }
        return loaded
    }

    private fun permitOf(
        obj: JSONObject,
        id: String,
    ): SettingsPermit {
        val ns = obj.getString("namespace")
        val key = obj.getString("key")
        require(ns.isNotBlank() && key.isNotBlank()) { "blank settings permit in $id" }
        return SettingsPermit(ns, key)
    }

    /** The baselines file as it is on disk, for diagnostics; null when there is none. */
    fun rawFile(): String? = synchronized(lock) { storageFile.takeIf { it.exists() }?.readText() }

    private sealed interface RestoredValue {
        data class Setprop(
            val key: String,
            val value: String,
        ) : RestoredValue

        data class Settings(
            val permit: SettingsPermit,
            val value: String,
        ) : RestoredValue

        data class DeleteSetting(
            val permit: SettingsPermit,
        ) : RestoredValue
    }

    private companion object {
        const val TAG = "SystemExtrasRestore"
        const val BASELINES_VERSION = 1
    }
}

private fun flushToDisk(folder: File) {
    FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
}
