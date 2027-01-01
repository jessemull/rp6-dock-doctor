package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.pack.DevicePack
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
    private val baselines = mutableMapOf<String, List<DeviceWrite>>()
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
     * Record the values the dock actions of [extras] will overwrite, in one read and one save. Returns
     * the ids of the extras that may now write; one is left out when a value of its own could not be read,
     * after a second try, or the baselines could not be saved, since nothing could undo its write.
     */
    fun captureUndockBaselines(
        shell: PrivilegedHookShell,
        extras: List<SystemExtraPack>,
        device: DevicePack,
    ): Set<String> =
        synchronized(lock) {
            val (tracked, fresh) = extras.partition { it.id in baselines }
            val permitted = device.permittedKeys()
            val keys = fresh.associateWith { extra -> keysOf(extra).filter { it in permitted } }
            val held = shell.readAll(keys.values.flatten().toSet())
            val (readable, unreadable) =
                fresh.partition { extra -> keys.getValue(extra).none { held[it] == KeyRead.Failed } }
            unreadable.forEach { AppLog.w(TAG, "Could not read a value of ${it.id}; its dock write is skipped") }
            val captured =
                readable
                    .associate { extra -> extra.id to keys.getValue(extra).mapNotNull { undo(extra, it, held[it]) } }
                    .filterValues { it.isNotEmpty() }
            baselines.putAll(captured)
            val saved = captured.isEmpty() || persistLocked()
            if (!saved) {
                captured.keys.forEach { baselines.remove(it) }
                AppLog.w(TAG, "Baselines for ${captured.keys} not saved; dock writes skipped")
            }
            val ready = (tracked + readable).map { it.id }.toSet()
            if (saved) ready else ready - captured.keys
        }

    // Every key dockActions will write, so undock can put the user's values back. Also undockActions
    // keys, for older packs that only listed restore keys there.
    private fun keysOf(extra: SystemExtraPack): Set<DeviceKey> =
        (extra.dockActions + extra.undockActions).mapNotNull { it.deviceKey() }.toSet()

    /** The write that puts [key] back to what it held. */
    private fun undo(
        extra: SystemExtraPack,
        key: DeviceKey,
        held: KeyRead?,
    ): DeviceWrite? =
        when (held) {
            is KeyRead.Value ->
                when (key) {
                    is DeviceKey.Prop -> DeviceWrite.Setprop(key.name, held.value)
                    is DeviceKey.Setting -> DeviceWrite.Settings(key.permit, held.value)
                }
            KeyRead.Unset ->
                when (key) {
                    // An unset property is put back as empty, which reads back as unset.
                    is DeviceKey.Prop -> DeviceWrite.Setprop(key.name, "")
                    is DeviceKey.Setting -> settingsSentinel(extra, key)
                }
            KeyRead.Failed, null -> null
        }

    /**
     * Restore every captured extra, ignoring current toggle state. Each write uses the permit
     * recorded with its baseline, so a missing device pack, or one that no longer permits a key,
     * does not leave dock extras applied.
     */
    fun restoreAll(shell: PrivilegedHookShell) =
        exclusive {
            val snapshot = synchronized(lock) { baselines.mapValues { it.value.toList() } }
            val succeeded = putBack(shell, snapshot)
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
     * Write every saved value, then read them all back. Returns the extras whose values all took; the
     * caller keeps the baseline of any other and can try again. PServer reports no exit status, so the
     * read-back is the only evidence a restore took effect.
     */
    private fun putBack(
        shell: PrivilegedHookShell,
        saved: Map<String, List<DeviceWrite>>,
    ): Set<String> {
        val writes = saved.values.flatten()
        if (writes.isEmpty()) return emptySet()
        val keys = writes.map { it.target }.toSet()
        if (!shell.write(writes, permitted = keys)) {
            AppLog.w(TAG, "Restore not delivered; keeping baselines for ${saved.keys}")
            return emptySet()
        }
        val held = shell.readAll(keys)
        return saved
            .filter { (extraId, values) ->
                val wrong = values.filterNot { tookEffect(it, held[it.target]) }
                wrong.forEach { AppLog.w(TAG, "Restore did not read back: $it; keeping baseline for $extraId") }
                wrong.isEmpty()
            }.keys
    }

    private fun tookEffect(
        write: DeviceWrite,
        held: KeyRead?,
    ): Boolean =
        when (write) {
            is DeviceWrite.Setprop ->
                if (held == KeyRead.Unset) write.value.isEmpty() else held == KeyRead.Value(write.value)
            is DeviceWrite.Settings -> held == KeyRead.Value(write.value)
            is DeviceWrite.DeleteSetting -> held == KeyRead.Unset
        }

    private fun settingsSentinel(
        extra: SystemExtraPack,
        key: DeviceKey.Setting,
    ): DeviceWrite {
        val name = "${key.permit.namespace}/${key.permit.key}"
        val fallback = extra.undockActions.firstOrNull { it.deviceKey() == key }?.value
        return if (fallback != null) {
            AppLog.w(TAG, "Baseline settings unset for $name; restore pack default")
            DeviceWrite.Settings(key.permit, fallback)
        } else {
            AppLog.w(TAG, "Baseline settings unset for $name; restore by delete")
            DeviceWrite.DeleteSetting(key.permit)
        }
    }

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
                            is DeviceWrite.Setprop ->
                                JSONObject()
                                    .put("kind", "setprop")
                                    .put("key", value.key)
                                    .put("value", value.value)
                            is DeviceWrite.Settings ->
                                JSONObject()
                                    .put("kind", "settings")
                                    .put("namespace", value.permit.namespace)
                                    .put("key", value.permit.key)
                                    .put("value", value.value)
                            is DeviceWrite.DeleteSetting ->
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
                    is DeviceWrite.Setprop -> RestoreEntry.Setprop(value.key, value.value)
                    is DeviceWrite.Settings ->
                        RestoreEntry.SettingsPut(value.permit.namespace, value.permit.key, value.value)
                    is DeviceWrite.DeleteSetting ->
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

    private fun loadFromDisk(file: File): Map<String, List<DeviceWrite>> {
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

    private fun parse(text: String): Map<String, List<DeviceWrite>> {
        val root = JSONObject(text)
        val extras = root.getJSONObject("extras")
        val loaded = mutableMapOf<String, List<DeviceWrite>>()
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
                                add(DeviceWrite.Setprop(key, obj.getString("value")))
                            }
                            "settings" ->
                                add(
                                    DeviceWrite.Settings(permitOf(obj, id), obj.getString("value")),
                                )
                            "settings-delete" -> add(DeviceWrite.DeleteSetting(permitOf(obj, id)))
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

    private companion object {
        const val TAG = "SystemExtrasRestore"
        const val BASELINES_VERSION = 1
    }
}

private fun flushToDisk(folder: File) {
    FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
}
