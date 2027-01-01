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
    private val pause: (Long) -> Unit = Thread::sleep,
    /** A clock that only moves forward, in milliseconds. */
    val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    val charging: ChargingWatch = ChargingWatch(),
    private val flushFolder: (File) -> Unit = ::flushToDisk,
) {
    private val lock = Any()

    // Held across device writes and restores; [lock] only guards the in-memory and on-disk baselines.
    private val deviceLock = Any()
    private val baselines = mutableMapOf<String, List<Baseline>>()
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
            // Every key any of its options writes, so switching between them keeps the first value.
            val late = extra.firmwareRewrites.map { it.action.target }.toSet()
            val captured =
                extra.changes.mapNotNull { action ->
                    // Another applied extra may have changed it already; what it replaced is the original.
                    val held =
                        baselines.values.firstNotNullOfOrNull { saved ->
                            saved.firstOrNull { it.target == action.target }
                        }
                    if (held != null) return@mapNotNull Baseline(held.value, late = action.target in late)
                    when (val read = readBaseline(shell, extra, action, device)) {
                        is BaselineRead.Saved -> Baseline(read.value, late = action.target in late)
                        BaselineRead.NotWritten -> null
                        BaselineRead.Failed -> {
                            AppLog.w(TAG, "Could not read ${action.target}; ${extra.id} dock write skipped")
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
    fun restoreAll(shell: PrivilegedHookShell) = exclusive { restore(shell, trackedExtraIds()) }

    /**
     * Restore only [extraIds]. A setting that another captured extra also changes is left as it is:
     * that extra still holds the same original value.
     */
    fun restore(
        shell: PrivilegedHookShell,
        extraIds: Set<String>,
    ) = exclusive {
        val (going, staying) = synchronized(lock) { baselines.toMap() }.entries.partition { it.key in extraIds }
        val held = staying.flatMap { it.value }.map { it.target }.toSet()
        val values =
            going
                .flatMap { it.value }
                .filter { it.target !in held }
                .groupBy { it.target }
                .map { (_, same) -> same.first().copy(late = same.any { it.late }) }
        val (late, rest) = values.partition { it.late }
        val (doNotDisturb, others) = rest.partition { it.value == RestoredValue.DoNotDisturbOff }
        // The firmware and Android each answer some of these a moment later. Those go first, so that the
        // others are written during the wait.
        val silencedAtMs = clock()
        val unsent = doNotDisturb.filterNot { write(shell, it.value) }
        val causes =
            going
                .filter { entry ->
                    entry.value.any { it.late }
                }.flatMap { it.value }
                .map { it.target }
                .toSet()
        val (answered, unanswered) = others.partition { it.target in causes }
        val failed = answered.filterNot { putBack(shell, it.value) }.toMutableList()
        val answeredAtMs = clock()
        failed += unanswered.filterNot { putBack(shell, it.value) }
        if (late.isNotEmpty()) {
            waitForFirmware(answeredAtMs)
            failed += late.filterNot { putBack(shell, it.value) }
        }
        failed += unsent + (doNotDisturb - unsent.toSet()).filterNot { tookEffect(shell, it.value, silencedAtMs) }
        val failedTargets = failed.map { it.target }.toSet()
        val (incomplete, succeeded) = going.partition { entry -> entry.value.any { it.target in failedTargets } }
        incomplete.forEach { AppLog.w(TAG, "Restore incomplete; keeping baseline for ${it.key}") }
        if (succeeded.isNotEmpty()) {
            synchronized(lock) {
                succeeded.forEach { baselines.remove(it.key) }
                if (!persistLocked()) forgetSavedLocked()
            }
        }
    }

    /**
     * While [extraId] is still applied, write its original value of [target], as changed by [whileDocked],
     * because the firmware has written there. False when that failed.
     */
    fun writeOriginal(
        shell: PrivilegedHookShell,
        extraId: String,
        target: String,
        whileDocked: (String) -> String,
    ): Boolean =
        exclusive {
            val saved = synchronized(lock) { baselines[extraId]?.firstOrNull { it.target == target } }?.value
            when (saved) {
                null -> true
                is RestoredValue.Settings -> putBack(shell, saved.copy(value = whileDocked(saved.value)))
                else -> putBack(shell, saved)
            }
        }

    /** Give the firmware time to react to a setting changed at [sinceMs] before correcting what it wrote. */
    fun waitForFirmware(sinceMs: Long) {
        val left = FIRMWARE_SETTLE_MS - (clock() - sinceMs)
        if (left > 0) pause(left)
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
     * False when the write failed or did not read back as the saved value, so the caller keeps
     * the baseline and can try again. PServer reports no exit status, so the read-back is the only
     * evidence a restore took effect.
     */
    private fun putBack(
        shell: PrivilegedHookShell,
        value: RestoredValue,
    ): Boolean = write(shell, value) && tookEffect(shell, value, clock())

    private fun write(
        shell: PrivilegedHookShell,
        value: RestoredValue,
    ): Boolean {
        val wrote =
            when (value) {
                is RestoredValue.Setprop -> shell.setprop(value.key, value.value, setOf(value.key))
                is RestoredValue.Settings -> shell.settingsPut(value.permit, value.value, setOf(value.permit))
                is RestoredValue.DeleteSetting -> shell.settingsDelete(value.permit, setOf(value.permit))
                RestoredValue.DoNotDisturbOff -> shell.setDoNotDisturb(on = false)
            }
        if (!wrote) AppLog.w(TAG, "SKIP restore failed: $value")
        return wrote
    }

    private fun tookEffect(
        shell: PrivilegedHookShell,
        value: RestoredValue,
        writtenAtMs: Long,
    ): Boolean {
        val restored =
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
                // Android applies this one a moment after the command returns.
                RestoredValue.DoNotDisturbOff ->
                    shell.readDoNotDisturb() == false ||
                        run {
                            waitForFirmware(writtenAtMs)
                            shell.readDoNotDisturb() == false
                        }
            }
        if (!restored) AppLog.w(TAG, "Restore did not read back: $value")
        return restored
    }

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
    ): BaselineRead =
        when (action.type) {
            "setprop" ->
                action.key
                    ?.takeIf { it in device.permittedSetprops }
                    ?.let { readSetpropBaseline(shell, it) }
            "settings" ->
                SettingsPermit(action.namespace.orEmpty(), action.key.orEmpty())
                    .takeIf { it in device.permittedSettings }
                    ?.let { readSettingsBaseline(shell, extra, action, it) }
            "dnd" ->
                when (shell.readDoNotDisturb() ?: shell.readDoNotDisturb()) {
                    false -> BaselineRead.Saved(RestoredValue.DoNotDisturbOff)
                    // Already on, so it is the user's own and docking leaves it alone.
                    true -> BaselineRead.NotWritten
                    null -> BaselineRead.Failed
                }
            else -> null
        } ?: BaselineRead.NotWritten

    private fun readSetpropBaseline(
        shell: PrivilegedHookShell,
        key: String,
    ): BaselineRead =
        when (val read = shell.readSetprop(key).takeIf { it != SetpropRead.Failed } ?: shell.readSetprop(key)) {
            is SetpropRead.Value -> BaselineRead.Saved(RestoredValue.Setprop(key, read.value))
            // An unset property is put back as empty, which reads back as unset.
            SetpropRead.Unset -> BaselineRead.Saved(RestoredValue.Setprop(key, ""))
            SetpropRead.Failed -> BaselineRead.Failed
        }

    private fun readSettingsBaseline(
        shell: PrivilegedHookShell,
        extra: SystemExtraPack,
        action: HookAction,
        permit: SettingsPermit,
    ): BaselineRead =
        when (
            val read = shell.readSettings(permit).takeIf { it != SettingsRead.Failed } ?: shell.readSettings(permit)
        ) {
            is SettingsRead.Value ->
                BaselineRead.Saved(RestoredValue.Settings(permit, charging.ownValue(permit.key, read.value)))
            SettingsRead.Unset -> BaselineRead.Saved(settingsSentinel(extra, action, permit))
            SettingsRead.Failed -> BaselineRead.Failed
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
    ): String? = extra.undockActions.firstOrNull { it.target == action.target }?.value

    /** Write the baselines durably. False when they are not safely on disk. */
    private fun persistLocked(): Boolean {
        val file = storageFile
        if (frozen) return false
        return runCatching {
            val root = JSONObject().put("version", BASELINES_VERSION)
            val extras = JSONObject()
            baselines.forEach { (id, values) ->
                val arr = JSONArray()
                values.forEach { (value, late) ->
                    val saved =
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
                            RestoredValue.DoNotDisturbOff -> JSONObject().put("kind", "dnd-off")
                        }
                    if (late) saved.put("late", true)
                    arr.put(saved)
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
        // One line per setting, and last the ones the firmware rewrites because of the others.
        val saved = baselines.values.flatten().groupBy { it.target }
        val entries =
            saved.values.sortedBy { same -> same.any { it.late } }.map { same ->
                val value = same.first().value
                when (value) {
                    is RestoredValue.Setprop -> RestoreEntry.Setprop(value.key, value.value)
                    is RestoredValue.Settings ->
                        RestoreEntry.SettingsPut(value.permit.namespace, value.permit.key, value.value)
                    is RestoredValue.DeleteSetting ->
                        RestoreEntry.SettingsDelete(value.permit.namespace, value.permit.key)
                    RestoredValue.DoNotDisturbOff -> RestoreEntry.DoNotDisturbOff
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

    private fun loadFromDisk(file: File): Map<String, List<Baseline>> {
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

    private fun parse(text: String): Map<String, List<Baseline>> {
        val root = JSONObject(text)
        val extras = root.getJSONObject("extras")
        val loaded = mutableMapOf<String, List<Baseline>>()
        extras.keys().forEach { id ->
            val arr = extras.getJSONArray(id)
            val values =
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val value =
                            when (val kind = obj.optString("kind")) {
                                "setprop" -> {
                                    val key = obj.getString("key")
                                    require(key.isNotBlank()) { "blank setprop key in $id" }
                                    RestoredValue.Setprop(key, obj.getString("value"))
                                }
                                "settings" -> RestoredValue.Settings(permitOf(obj, id), obj.getString("value"))
                                "settings-delete" -> RestoredValue.DeleteSetting(permitOf(obj, id))
                                "dnd-off" -> RestoredValue.DoNotDisturbOff
                                else -> throw IllegalArgumentException("unknown baseline kind '$kind' in $id")
                            }
                        add(Baseline(value, late = obj.optBoolean("late", false)))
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

    /** [late] when the firmware also writes it, shortly after another value of the same extra changes. */
    private data class Baseline(
        val value: RestoredValue,
        val late: Boolean,
    ) {
        val target: String get() = value.target
    }

    private sealed interface RestoredValue {
        /** The same as [HookAction.target] of an action that writes it. */
        val target: String

        data class Setprop(
            val key: String,
            val value: String,
        ) : RestoredValue {
            override val target get() = HookAction("setprop", key = key).target
        }

        data class Settings(
            val permit: SettingsPermit,
            val value: String,
        ) : RestoredValue {
            override val target get() = permit.target
        }

        data class DeleteSetting(
            val permit: SettingsPermit,
        ) : RestoredValue {
            override val target get() = permit.target
        }

        data object DoNotDisturbOff : RestoredValue {
            override val target get() = HookAction("dnd").target
        }
    }

    private companion object {
        const val TAG = "SystemExtrasRestore"
        const val BASELINES_VERSION = 1

        // Retroid's own app answers a performance change within 0.3 seconds.
        const val FIRMWARE_SETTLE_MS = 1_000L
    }
}

private val SettingsPermit.target get() = HookAction("settings", namespace = namespace, key = key).target

private fun flushToDisk(folder: File) {
    FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
}
