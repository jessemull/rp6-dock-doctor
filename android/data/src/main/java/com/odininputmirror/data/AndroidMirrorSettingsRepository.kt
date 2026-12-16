package com.odininputmirror.data

import android.content.Context
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.repository.MirrorSettingsRepository

class AndroidMirrorSettingsRepository internal constructor(
    private val prefs: android.content.SharedPreferences,
) : MirrorSettingsRepository {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
    )

    override fun getSettings(): MirrorSettings {
        val controllerSlotIds = readOrMigrateControllerSlots()
        if (ControllerSlots.isConfigured(controllerSlotIds)) {
            clearLeftoverManualPick()
        }
        val playerOneId = ControllerSlots.playerOneId(controllerSlotIds)
        return MirrorSettings(
            source = prefs.getString(KEY_SOURCE, null),
            target = prefs.getString(KEY_TARGET, null),
            sourceGuid = prefs.getString(KEY_SOURCE_GUID, null),
            targetGuid = prefs.getString(KEY_TARGET_GUID, null),
            homeAsBack = prefs.getBoolean(KEY_HOME_AS_BACK, false),
            comboHoldKillApp = prefs.getBoolean(KEY_COMBO_HOLD_KILL_APP, false),
            virtualMouse = prefs.getBoolean(KEY_VIRTUAL_MOUSE, false),
            autoMirrorEnabled = prefs.getBoolean(KEY_AUTO_MIRROR_ENABLED, true),
            expectedRunning = prefs.getBoolean(KEY_EXPECTED_RUNNING, false),
            startedAt = prefs.getLong(KEY_STARTED_AT, 0L),
            manualInternalGuid = prefs.getString(KEY_MANUAL_INTERNAL_GUID, null),
            manualExternalGuid = prefs.getString(KEY_MANUAL_EXTERNAL_GUID, null),
            manualExternalName = prefs.getString(KEY_MANUAL_EXTERNAL_NAME, null),
            manualExternalId = prefs.getString(KEY_MANUAL_EXTERNAL_ID, null),
            controllerSlotIds = controllerSlotIds,
            controllerSlotNames = readControllerSlotNames(controllerSlotIds),
            favoriteExternalId = playerOneId,
            favoriteExternalName = prefs.getString(KEY_FAVORITE_EXTERNAL_NAME, null),
            startedHideNodes = prefs.getString(KEY_STARTED_HIDE_NODES, null)
                ?.split('\n')
                ?.filter { it.isNotBlank() }
                .orEmpty(),
            startedExtraPads = decodeStartedExtraPads(prefs.getString(KEY_STARTED_EXTRA_PADS, null)),
            configGeneration = prefs.getLong(KEY_CONFIG_GENERATION, 0L),
            masterEnabled = prefs.getBoolean(KEY_MASTER_ENABLED, true),
            connectDebounceMs = prefs.getLong(KEY_CONNECT_DEBOUNCE_MS, 300L),
            disconnectDebounceMs = prefs.getLong(KEY_DISCONNECT_DEBOUNCE_MS, 750L),
            manualModeOverride = PadMode.fromStorage(prefs.getString(KEY_MANUAL_MODE_OVERRIDE, null)),
            padPriorityIds = ControllerSlots.extraIds(controllerSlotIds).filter { it.isNotBlank() },
            rumbleEnabled = prefs.getBoolean(KEY_RUMBLE_ENABLED, true),
            rumbleStrength = prefs.getInt(KEY_RUMBLE_STRENGTH, 100).coerceIn(0, 100),
            hookPackageNames = prefs.getString(KEY_HOOK_PACKAGE_NAMES, null)
                ?.split('\n')
                ?.filter { it.isNotBlank() }
                .orEmpty(),
            systemExtrasEnabled = prefs.getBoolean(KEY_SYSTEM_EXTRAS_ENABLED, false),
            enabledSystemExtraIds = prefs.getString(KEY_ENABLED_SYSTEM_EXTRA_IDS, null)
                ?.split('\n')
                ?.filter { it.isNotBlank() }
                .orEmpty(),
            setupCompleted = prefs.getBoolean(KEY_SETUP_COMPLETED, false),
        )
    }

    private fun readOrMigrateControllerSlots(): List<String> {
        if (prefs.contains(KEY_CONTROLLER_SLOT_IDS)) {
            return ControllerSlots.decode(prefs.getString(KEY_CONTROLLER_SLOT_IDS, null))
        }
        val favorite = prefs.getString(KEY_FAVORITE_EXTERNAL_ID, null)
        val priority = prefs.getString(KEY_PAD_PRIORITY_IDS, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val migrated = ControllerSlots.migrateFromLegacy(favorite, priority)
        prefs.edit()
            .putString(KEY_CONTROLLER_SLOT_IDS, ControllerSlots.encode(migrated))
            .apply()
        return migrated
    }

    /** Names parallel to slots; seed P1 from favoriteExternalName when the names key is missing. */
    private fun readControllerSlotNames(ids: List<String>): List<String> {
        if (prefs.contains(KEY_CONTROLLER_SLOT_NAMES)) {
            return ControllerSlots.decode(prefs.getString(KEY_CONTROLLER_SLOT_NAMES, null))
        }
        val seeded = ControllerSlots.empty().toMutableList()
        if (ids.getOrNull(0).orEmpty().isNotBlank()) {
            seeded[0] = prefs.getString(KEY_FAVORITE_EXTERNAL_NAME, null).orEmpty()
        }
        prefs.edit()
            .putString(KEY_CONTROLLER_SLOT_NAMES, ControllerSlots.encode(seeded))
            .apply()
        return seeded
    }

    // Records which mirror was started. The live options are deliberately NOT written back here:
    // they are the user's settings, not part of the start, and the request carries the values read
    // at the start of the tick — writing them would undo a toggle the user flipped while the launch
    // was in flight. The daemon picks up any such change through the config generation instead.
    override fun saveStarted(request: MirrorStartRequest, startedAt: Long) {
        prefs.edit()
            .putString(KEY_SOURCE, request.source)
            .putString(KEY_TARGET, request.target)
            .putString(KEY_SOURCE_GUID, request.sourceGuid)
            .putString(KEY_TARGET_GUID, request.targetGuid)
            .putString(KEY_STARTED_HIDE_NODES, request.hideNodes.joinToString("\n"))
            .putString(KEY_STARTED_EXTRA_PADS, encodeStartedExtraPads(request.extraPads))
            .putBoolean(KEY_EXPECTED_RUNNING, true)
            .putLong(KEY_STARTED_AT, startedAt)
            .apply()
    }

    override fun setExpectedRunning(expectedRunning: Boolean) {
        prefs.edit().putBoolean(KEY_EXPECTED_RUNNING, expectedRunning).apply()
    }

    override fun setHomeAsBackEnabled(enabled: Boolean) = setLiveOption(KEY_HOME_AS_BACK, enabled)

    override fun setComboHoldKillAppEnabled(enabled: Boolean) = setLiveOption(KEY_COMBO_HOLD_KILL_APP, enabled)

    override fun setVirtualMouseEnabled(enabled: Boolean) = setLiveOption(KEY_VIRTUAL_MOUSE, enabled)

    // Options the running daemon can adopt without being restarted. The generation advances in the
    // same commit as the value: it is the number the daemon acknowledges once it has adopted the
    // change, so a value stored without advancing it would be a change nobody ever asks it to make.
    override fun bumpConfigGeneration() = synchronized(generationLock) {
        prefs.edit().putLong(KEY_CONFIG_GENERATION, prefs.getLong(KEY_CONFIG_GENERATION, 0L) + 1).apply()
    }

    private fun setLiveOption(key: String, enabled: Boolean) = synchronized(generationLock) {
        prefs.edit()
            .putBoolean(key, enabled)
            .putLong(KEY_CONFIG_GENERATION, prefs.getLong(KEY_CONFIG_GENERATION, 0L) + 1)
            .apply()
    }

    private companion object {
        /*
         * The generation is read-modify-written, and every writer runs on its own IO coroutine: two
         * toggles flipped in quick succession both read N and both write N+1, so the supervisor sees
         * the number it already pushed and the second change never reaches the daemon. It reads as a
         * setting that silently did nothing.
         *
         * Held on the companion rather than the instance because the settings are one file and
         * nothing guarantees one repository object per process — two instances synchronizing on
         * themselves would take two different locks and protect nothing.
         */
        val generationLock = Any()
    }

    override fun setAutoMirrorEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_MIRROR_ENABLED, enabled).apply()
    }

    override fun setManualInternalController(guid: String?) = setOptionalGuid(KEY_MANUAL_INTERNAL_GUID, guid)

    // Guid, name and id go in one edit: a pick stored half-written would match on the guid alone,
    // which is exactly the ambiguity the other two are there to resolve.
    override fun setManualExternalController(guid: String?, name: String?, id: String?) {
        prefs.edit().apply {
            if (guid.isNullOrBlank()) {
                remove(KEY_MANUAL_EXTERNAL_GUID)
                remove(KEY_MANUAL_EXTERNAL_NAME)
                remove(KEY_MANUAL_EXTERNAL_ID)
            } else {
                putString(KEY_MANUAL_EXTERNAL_GUID, guid)
                if (name.isNullOrBlank()) remove(KEY_MANUAL_EXTERNAL_NAME) else putString(KEY_MANUAL_EXTERNAL_NAME, name)
                if (id.isNullOrBlank()) remove(KEY_MANUAL_EXTERNAL_ID) else putString(KEY_MANUAL_EXTERNAL_ID, id)
            }
        }.apply()
    }

    override fun setFavoriteExternalController(id: String?, name: String?) {
        val currentIds = readOrMigrateControllerSlots()
        val currentNames = readControllerSlotNames(currentIds)
        val (slots, slotNames) = ControllerSlots.setSlotName(
            currentIds,
            currentNames,
            0,
            id,
            name,
        ) ?: return
        writeControllerSlots(slots, slotNames)
    }

    override fun setControllerSlotIds(ids: List<String>, names: List<String>?) {
        val slots = ControllerSlots.normalize(ids)
        val currentIds = readOrMigrateControllerSlots()
        val currentNames = readControllerSlotNames(currentIds)
        val slotNames = if (names != null) {
            ControllerSlots.normalize(names).mapIndexed { index, label ->
                if (slots[index].isBlank()) "" else label
            }
        } else {
            ControllerSlots.alignNames(currentIds, currentNames, slots)
        }
        writeControllerSlots(slots, slotNames)
    }

    private fun clearLeftoverManualPick() {
        if (!prefs.contains(KEY_MANUAL_EXTERNAL_GUID) &&
            !prefs.contains(KEY_MANUAL_EXTERNAL_NAME) &&
            !prefs.contains(KEY_MANUAL_EXTERNAL_ID)
        ) {
            return
        }
        prefs.edit()
            .remove(KEY_MANUAL_EXTERNAL_GUID)
            .remove(KEY_MANUAL_EXTERNAL_NAME)
            .remove(KEY_MANUAL_EXTERNAL_ID)
            .apply()
    }

    private fun writeControllerSlots(slots: List<String>, names: List<String>) {
        val playerOne = ControllerSlots.playerOneId(slots)
        val playerOneName = names.getOrNull(0)?.takeIf { playerOne != null && it.isNotBlank() }
        prefs.edit().apply {
            putString(KEY_CONTROLLER_SLOT_IDS, ControllerSlots.encode(slots))
            putString(KEY_CONTROLLER_SLOT_NAMES, ControllerSlots.encode(names))
            if (playerOne == null) {
                remove(KEY_FAVORITE_EXTERNAL_ID)
                remove(KEY_FAVORITE_EXTERNAL_NAME)
            } else {
                putString(KEY_FAVORITE_EXTERNAL_ID, playerOne)
                if (playerOneName == null) {
                    remove(KEY_FAVORITE_EXTERNAL_NAME)
                } else {
                    putString(KEY_FAVORITE_EXTERNAL_NAME, playerOneName)
                }
            }
            putString(
                KEY_PAD_PRIORITY_IDS,
                ControllerSlots.extraIds(slots).filter { it.isNotBlank() }.joinToString("\n"),
            )
            if (ControllerSlots.isConfigured(slots)) {
                remove(KEY_MANUAL_EXTERNAL_GUID)
                remove(KEY_MANUAL_EXTERNAL_NAME)
                remove(KEY_MANUAL_EXTERNAL_ID)
            }
        }.apply()
    }

    private fun setOptionalGuid(key: String, guid: String?) {
        prefs.edit().apply {
            if (guid.isNullOrBlank()) {
                remove(key)
            } else {
                putString(key, guid)
            }
        }.apply()
    }

    override fun setMasterEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MASTER_ENABLED, enabled).apply()
    }

    override fun setManualModeOverride(mode: PadMode?) {
        prefs.edit().apply {
            if (mode == null) {
                remove(KEY_MANUAL_MODE_OVERRIDE)
            } else {
                putString(KEY_MANUAL_MODE_OVERRIDE, mode.name)
            }
        }.apply()
    }

    override fun setConnectDebounceMs(ms: Long) {
        prefs.edit().putLong(KEY_CONNECT_DEBOUNCE_MS, ms.coerceAtLeast(0L)).apply()
    }

    override fun setDisconnectDebounceMs(ms: Long) {
        prefs.edit().putLong(KEY_DISCONNECT_DEBOUNCE_MS, ms.coerceAtLeast(0L)).apply()
    }

    override fun setPadPriorityIds(ids: List<String>) {
        // Legacy API: write extras into slots 1–3; keep current P1.
        val current = readOrMigrateControllerSlots().toMutableList()
        val extras = ids.map { it.trim() }.filter { it.isNotBlank() }.take(3)
        for (i in 1 until ControllerSlots.COUNT) {
            current[i] = extras.getOrElse(i - 1) { "" }
        }
        setControllerSlotIds(current)
    }

    override fun setRumbleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RUMBLE_ENABLED, enabled).apply()
    }

    override fun setRumbleStrength(strength: Int) {
        prefs.edit().putInt(KEY_RUMBLE_STRENGTH, strength.coerceIn(0, 100)).apply()
    }

    override fun setHookPackageNames(packages: List<String>) {
        prefs.edit().putString(KEY_HOOK_PACKAGE_NAMES, packages.joinToString("\n")).apply()
    }

    override fun setSystemExtrasEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SYSTEM_EXTRAS_ENABLED, enabled).apply()
    }

    override fun setEnabledSystemExtraIds(ids: List<String>) {
        prefs.edit().putString(KEY_ENABLED_SYSTEM_EXTRA_IDS, ids.joinToString("\n")).apply()
    }

    override fun setSetupCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_SETUP_COMPLETED, completed).apply()
    }
}
