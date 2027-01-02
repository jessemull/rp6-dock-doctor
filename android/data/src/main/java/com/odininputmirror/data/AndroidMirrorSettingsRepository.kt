package com.odininputmirror.data

import android.content.Context
import android.content.SharedPreferences
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import java.io.IOException

/**
 * The user's settings, in a file that carries its own schema version.
 *
 * Migrations run once, in order, the first time anything touches the file, and each step stamps the
 * version it reached in the same commit as its edits, so an interrupted run resumes where it stopped.
 * A file stamped newer than [SCHEMA_VERSION] came from a later version of the app: it is read as well
 * as it can be, never written, and [isSchemaSupported] says so until the user resets.
 */
class AndroidMirrorSettingsRepository internal constructor(
    private val prefs: SharedPreferences,
    // Only the schema 2 migration writes here, moving the launch record out of the settings.
    private val runtimePrefs: SharedPreferences,
) : MirrorSettingsRepository {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
        context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE),
    )

    @Volatile
    private var schema: Int? = null

    private val migrations: List<(SharedPreferences.Editor) -> Unit> =
        listOf(
            ::slotsFromLegacyKeys,
            ::moveRuntimeState,
            ::dockControllerFromLegacyKeys,
        )

    override fun isSchemaSupported(): Boolean = schemaVersion() <= SCHEMA_VERSION

    override fun getSettings(): MirrorSettings {
        schemaVersion()
        // Read ahead of what it counts: a change that lands meanwhile then differs from the number
        // here, and is applied again rather than missed.
        val configGeneration = prefs.getLong(KEY_CONFIG_GENERATION, 0L)
        val controllerSlotIds = ControllerSlots.decode(prefs.getString(KEY_CONTROLLER_SLOT_IDS, null))
        val slotsConfigured = ControllerSlots.isConfigured(controllerSlotIds)
        val playerOneId = ControllerSlots.playerOneId(controllerSlotIds)
        return MirrorSettings(
            homeAsBack = prefs.getBoolean(KEY_HOME_AS_BACK, false),
            selectR1Home = prefs.getBoolean(KEY_SELECT_R1_HOME, prefs.getBoolean(KEY_SELECT_R1_CLOSE, true)),
            virtualMouse = prefs.getBoolean(KEY_VIRTUAL_MOUSE, false),
            selectL1Back = prefs.getBoolean(KEY_SELECT_L1_BACK, true),
            dockController = DockController.fromStorage(prefs.getString(KEY_DOCK_CONTROLLER, null)),
            manualInternalGuid = prefs.getString(KEY_MANUAL_INTERNAL_GUID, null),
            manualInternalId = prefs.getString(KEY_MANUAL_INTERNAL_ID, null),
            manualExternalGuid = if (slotsConfigured) null else prefs.getString(KEY_MANUAL_EXTERNAL_GUID, null),
            manualExternalName = if (slotsConfigured) null else prefs.getString(KEY_MANUAL_EXTERNAL_NAME, null),
            manualExternalId = if (slotsConfigured) null else prefs.getString(KEY_MANUAL_EXTERNAL_ID, null),
            controllerSlotIds = controllerSlotIds,
            controllerSlotNames = ControllerSlots.decode(prefs.getString(KEY_CONTROLLER_SLOT_NAMES, null)),
            favoriteExternalId = playerOneId,
            favoriteExternalName = prefs.getString(KEY_FAVORITE_EXTERNAL_NAME, null),
            configGeneration = configGeneration,
            masterEnabled = prefs.getBoolean(KEY_MASTER_ENABLED, true),
            connectDebounceMs = withinDelayLimits(prefs.getLong(KEY_CONNECT_DEBOUNCE_MS, 300L)),
            disconnectDebounceMs = withinDelayLimits(prefs.getLong(KEY_DISCONNECT_DEBOUNCE_MS, 750L)),
            bluetoothReconnect = prefs.getBoolean(KEY_BLUETOOTH_RECONNECT, true),
            padPriorityIds = ControllerSlots.extraIds(controllerSlotIds).filter { it.isNotBlank() },
            hookPackageNames = prefs.lines(KEY_HOOK_PACKAGE_NAMES),
            // Before the list was its own setting, every app on Auto-Close was a turned-on one.
            autoCloseAppNames =
                if (prefs.contains(KEY_AUTO_CLOSE_APP_NAMES)) {
                    prefs.lines(KEY_AUTO_CLOSE_APP_NAMES)
                } else {
                    prefs.lines(KEY_HOOK_PACKAGE_NAMES)
                },
            systemExtrasEnabled = prefs.getBoolean(KEY_SYSTEM_EXTRAS_ENABLED, false),
            enabledSystemExtraIds = prefs.lines(KEY_ENABLED_SYSTEM_EXTRA_IDS),
            systemExtraChoices = prefs.pairs(KEY_SYSTEM_EXTRA_CHOICES),
            systemExtraNumbers =
                prefs
                    .pairs(KEY_SYSTEM_EXTRA_NUMBERS)
                    .mapNotNull { (id, number) -> number.toIntOrNull()?.let { id to it } }
                    .toMap(),
            setupCompleted = prefs.getBoolean(KEY_SETUP_COMPLETED, false),
        )
    }

    private fun schemaVersion(): Int =
        schema ?: synchronized(schemaLock) {
            schema ?: migrate().also { schema = it }
        }

    private fun migrate(): Int {
        val stored =
            when {
                prefs.contains(KEY_SCHEMA_VERSION) -> prefs.getInt(KEY_SCHEMA_VERSION, 0)
                // A fresh install has nothing to migrate.
                prefs.all.isEmpty() -> SCHEMA_VERSION.also { prefs.edit().putInt(KEY_SCHEMA_VERSION, it).commit() }
                else -> 0
            }
        if (stored > SCHEMA_VERSION) {
            AppLog.w(TAG, "Settings schema $stored is newer than this build's $SCHEMA_VERSION; leaving them untouched")
            return stored
        }
        for (version in stored until SCHEMA_VERSION) {
            val edit = prefs.edit()
            migrations[version](edit)
            edit.putInt(KEY_SCHEMA_VERSION, version + 1).commit()
            AppLog.i(TAG, "Migrated settings to schema ${version + 1}")
        }
        return SCHEMA_VERSION
    }

    // 0 -> 1: the pre-Controllers favourite and priority list become the four slots, and are then
    // deleted rather than kept in step with them.
    private fun slotsFromLegacyKeys(edit: SharedPreferences.Editor) {
        val slots =
            if (prefs.contains(KEY_CONTROLLER_SLOT_IDS)) {
                ControllerSlots.decode(prefs.getString(KEY_CONTROLLER_SLOT_IDS, null))
            } else {
                ControllerSlots
                    .migrateFromLegacy(
                        prefs.getString(LEGACY_KEY_FAVORITE_EXTERNAL_ID, null),
                        prefs.lines(LEGACY_KEY_PAD_PRIORITY_IDS),
                    ).also { edit.putString(KEY_CONTROLLER_SLOT_IDS, ControllerSlots.encode(it)) }
            }
        if (!prefs.contains(KEY_CONTROLLER_SLOT_NAMES)) {
            val names = ControllerSlots.empty().toMutableList()
            if (slots[0].isNotBlank()) names[0] = prefs.getString(KEY_FAVORITE_EXTERNAL_NAME, null).orEmpty()
            edit.putString(KEY_CONTROLLER_SLOT_NAMES, ControllerSlots.encode(names))
        }
        if (ControllerSlots.isConfigured(slots)) edit.clearManualPick()
        edit.remove(LEGACY_KEY_FAVORITE_EXTERNAL_ID)
        edit.remove(LEGACY_KEY_PAD_PRIORITY_IDS)
    }

    // 1 -> 2: what was last launched moves to its own file. Copied before it is removed here, so a
    // crash between the two commits only repeats the copy.
    private fun moveRuntimeState(edit: SharedPreferences.Editor) {
        val all = prefs.all
        val moved = runtimePrefs.edit()
        for (key in RUNTIME_KEYS) {
            when (val value = all[key]) {
                is String -> moved.putString(key, value)
                is Boolean -> moved.putBoolean(key, value)
                is Long -> moved.putLong(key, value)
                is Int -> moved.putInt(key, value)
            }
            edit.remove(key)
        }
        if (!moved.commit()) AppLog.w(TAG, "Could not copy the launch record; the next tick starts fresh")
    }

    // 2 -> 3: Automatic Forwarding and the stored TV/handheld override become one choice. An
    // override decided every dock it outlived, so it wins over the switch; then both go, along
    // with the rumble settings that no longer exist.
    private fun dockControllerFromLegacyKeys(edit: SharedPreferences.Editor) {
        val choice =
            when (prefs.getString(LEGACY_KEY_MANUAL_MODE_OVERRIDE, null)) {
                "TvPad" -> DockController.External
                "Handheld" -> DockController.BuiltIn
                else ->
                    if (prefs.getBoolean(LEGACY_KEY_AUTO_MIRROR_ENABLED, true)) {
                        DockController.External
                    } else {
                        DockController.BuiltIn
                    }
            }
        edit.putString(KEY_DOCK_CONTROLLER, choice.name)
        for (key in listOf(
            LEGACY_KEY_AUTO_MIRROR_ENABLED,
            LEGACY_KEY_MANUAL_MODE_OVERRIDE,
            LEGACY_KEY_RUMBLE_ENABLED,
            LEGACY_KEY_RUMBLE_STRENGTH,
        )) {
            edit.remove(key)
        }
    }

    private inline fun write(
        confirm: Boolean = false,
        block: SharedPreferences.Editor.() -> Unit,
    ) {
        if (!isSchemaSupported()) {
            AppLog.w(TAG, "Settings are from a newer version of the app; not saving over them")
            return
        }
        val edit = prefs.edit().apply(block)
        // Only commit says whether the disk took it. The value still changes for this process.
        if (!confirm) {
            edit.apply()
        } else if (!edit.commit()) {
            throw IOException("The setting was not saved")
        }
    }

    override fun setHomeAsBackEnabled(enabled: Boolean) = setLiveOption(KEY_HOME_AS_BACK, enabled)

    override fun setSelectR1HomeEnabled(enabled: Boolean) = setLiveOption(KEY_SELECT_R1_HOME, enabled)

    override fun setSelectL1BackEnabled(enabled: Boolean) = setLiveOption(KEY_SELECT_L1_BACK, enabled)

    override fun setVirtualMouseEnabled(enabled: Boolean) = setLiveOption(KEY_VIRTUAL_MOUSE, enabled)

    // Options the running daemon can adopt without being restarted. The generation advances in the
    // same commit as the value: it is the number the daemon acknowledges once it has adopted the
    // change, so a value stored without advancing it would be a change nobody ever asks it to make.
    override fun bumpConfigGeneration() =
        synchronized(generationLock) {
            write { putLong(KEY_CONFIG_GENERATION, prefs.getLong(KEY_CONFIG_GENERATION, 0L) + 1) }
        }

    private fun setLiveOption(
        key: String,
        enabled: Boolean,
    ) = synchronized(generationLock) {
        write {
            putBoolean(key, enabled)
            putLong(KEY_CONFIG_GENERATION, prefs.getLong(KEY_CONFIG_GENERATION, 0L) + 1)
        }
    }

    internal companion object {
        private const val TAG = "MirrorSettings"

        // Bump with a new entry at the end of `migrations`; never reorder or edit a shipped one.
        const val SCHEMA_VERSION = 3

        /*
         * The generation is read-modify-written, and every writer runs on its own IO coroutine: two
         * toggles flipped in quick succession both read N and both write N+1, so the supervisor sees
         * the number it already pushed and the second change never reaches the daemon. It reads as a
         * setting that silently did nothing.
         *
         * Held on the companion rather than the instance because the settings are one file and
         * nothing guarantees one repository object per process — two instances synchronizing on
         * themselves would take two different locks and protect nothing. The schema lock is shared
         * for the same reason: two instances must not both run the migrations.
         */
        private val generationLock = Any()
        private val schemaLock = Any()
    }

    override fun setDockController(choice: DockController) = write { putString(KEY_DOCK_CONTROLLER, choice.name) }

    override fun setManualInternalController(
        guid: String?,
        id: String?,
    ) = write {
        if (guid.isNullOrBlank()) {
            remove(KEY_MANUAL_INTERNAL_GUID)
            remove(KEY_MANUAL_INTERNAL_ID)
        } else {
            putString(KEY_MANUAL_INTERNAL_GUID, guid)
            if (id.isNullOrBlank()) remove(KEY_MANUAL_INTERNAL_ID) else putString(KEY_MANUAL_INTERNAL_ID, id)
        }
    }

    // Guid, name and id go in one edit: a pick stored half-written would match on the guid alone,
    // which is exactly the ambiguity the other two are there to resolve.
    override fun setManualExternalController(
        guid: String?,
        name: String?,
        id: String?,
    ) = write {
        if (guid.isNullOrBlank()) {
            clearManualPick()
        } else {
            putString(KEY_MANUAL_EXTERNAL_GUID, guid)
            if (name.isNullOrBlank()) remove(KEY_MANUAL_EXTERNAL_NAME) else putString(KEY_MANUAL_EXTERNAL_NAME, name)
            if (id.isNullOrBlank()) remove(KEY_MANUAL_EXTERNAL_ID) else putString(KEY_MANUAL_EXTERNAL_ID, id)
        }
    }

    override fun setControllerSlotIds(
        ids: List<String>,
        names: List<String>?,
    ) {
        val current = getSettings()
        val slots = ControllerSlots.normalize(ids)
        val slotNames =
            if (names != null) {
                ControllerSlots.normalize(names).mapIndexed { index, label ->
                    if (slots[index].isBlank()) "" else label
                }
            } else {
                ControllerSlots.alignNames(current.controllerSlotIds, current.controllerSlotNames, slots)
            }
        val playerOneName = slotNames[0].takeIf { ControllerSlots.playerOneId(slots) != null && it.isNotBlank() }
        write {
            putString(KEY_CONTROLLER_SLOT_IDS, ControllerSlots.encode(slots))
            putString(KEY_CONTROLLER_SLOT_NAMES, ControllerSlots.encode(slotNames))
            if (playerOneName == null) {
                remove(KEY_FAVORITE_EXTERNAL_NAME)
            } else {
                putString(KEY_FAVORITE_EXTERNAL_NAME, playerOneName)
            }
            if (ControllerSlots.isConfigured(slots)) clearManualPick()
        }
    }

    override fun setMasterEnabled(enabled: Boolean) {
        var accepted = false
        write(confirm = true) {
            putBoolean(KEY_MASTER_ENABLED, enabled)
            accepted = true
        }
        // Logged only once saved: a refused or failed write must not read as done.
        if (accepted) AppLog.i(TAG, "RP6 Dock Doctor turned ${if (enabled) "on" else "off"}")
    }

    private fun withinDelayLimits(ms: Long) = ms.coerceIn(0L, MirrorSettings.MAX_DEBOUNCE_MS)

    override fun setConnectDebounceMs(ms: Long) = write { putLong(KEY_CONNECT_DEBOUNCE_MS, withinDelayLimits(ms)) }

    override fun setDisconnectDebounceMs(ms: Long) =
        write { putLong(KEY_DISCONNECT_DEBOUNCE_MS, withinDelayLimits(ms)) }

    override fun setBluetoothReconnectEnabled(enabled: Boolean) = write { putBoolean(KEY_BLUETOOTH_RECONNECT, enabled) }

    override fun setHookPackageNames(packages: List<String>) =
        write { putString(KEY_HOOK_PACKAGE_NAMES, packages.joinToString("\n")) }

    override fun setAutoCloseAppNames(packages: List<String>) =
        write { putString(KEY_AUTO_CLOSE_APP_NAMES, packages.joinToString("\n")) }

    override fun setSystemExtrasEnabled(enabled: Boolean) = write { putBoolean(KEY_SYSTEM_EXTRAS_ENABLED, enabled) }

    override fun setEnabledSystemExtraIds(ids: List<String>) =
        write { putString(KEY_ENABLED_SYSTEM_EXTRA_IDS, ids.joinToString("\n")) }

    override fun setSystemExtraChoices(choices: Map<String, String>) =
        write { putString(KEY_SYSTEM_EXTRA_CHOICES, choices.asLines()) }

    override fun setSystemExtraNumbers(numbers: Map<String, Int>) =
        write { putString(KEY_SYSTEM_EXTRA_NUMBERS, numbers.asLines()) }

    override fun setSetupCompleted(completed: Boolean) = write { putBoolean(KEY_SETUP_COMPLETED, completed) }

    /**
     * Puts [values], written by schema [from], in place of every setting and mapping, and runs the
     * migrations they have not been through. The master switch and whether setup was done stay, and the
     * generation advances so a running daemon takes the new options. False when it could not be saved.
     */
    internal fun restore(
        from: Int,
        values: Map<String, Any>,
    ): Boolean =
        synchronized(generationLock) {
            synchronized(schemaLock) {
                if (!isSchemaSupported()) return false
                val kept = prefs.all.filterKeys { it == KEY_MASTER_ENABLED || it == KEY_SETUP_COMPLETED }
                val edit = prefs.edit().clear()
                for ((key, value) in values + kept) edit.putAny(key, value ?: continue)
                edit
                    .putLong(KEY_CONFIG_GENERATION, prefs.getLong(KEY_CONFIG_GENERATION, 0L) + 1)
                    .putInt(KEY_SCHEMA_VERSION, from)
                    .commit()
                    .also {
                        schema = null
                        schemaVersion()
                    }
            }
        }

    // The one write a newer schema allows: it is how the user gets out of one.
    override fun resetToDefaults() {
        synchronized(schemaLock) {
            // Settings and mapping profiles share this file.
            prefs
                .edit()
                .clear()
                .putBoolean(KEY_MASTER_ENABLED, false)
                .putInt(KEY_SCHEMA_VERSION, SCHEMA_VERSION)
                .apply()
            schema = SCHEMA_VERSION
        }
    }
}

private fun Map<String, Any>.asLines(): String = entries.joinToString("\n") { (id, value) -> "$id=$value" }

private fun SharedPreferences.pairs(key: String): Map<String, String> =
    lines(key)
        .filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

private fun SharedPreferences.lines(key: String): List<String> =
    getString(key, null)
        ?.split('\n')
        ?.filter { it.isNotBlank() }
        .orEmpty()

private fun SharedPreferences.Editor.clearManualPick() {
    remove(KEY_MANUAL_EXTERNAL_GUID)
    remove(KEY_MANUAL_EXTERNAL_NAME)
    remove(KEY_MANUAL_EXTERNAL_ID)
}
