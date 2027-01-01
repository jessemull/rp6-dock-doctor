package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorSettings

interface MirrorSettingsRepository {
    fun getSettings(): MirrorSettings

    /**
     * False when the stored settings were written by a newer version of the app than this one. Their
     * meaning is then unknown: nothing privileged may act on them, writes are dropped, and the only
     * way forward is [resetToDefaults] (or reinstalling the newer version).
     */
    fun isSchemaSupported(): Boolean = true

    fun setHomeAsBackEnabled(enabled: Boolean)

    fun setSelectR1HomeEnabled(enabled: Boolean)

    fun setVirtualMouseEnabled(enabled: Boolean)

    fun setSelectL1BackEnabled(enabled: Boolean)

    fun setDockController(choice: DockController)

    /**
     * Saves the picked built-in controller, or clears the pick when [guid] is null or blank. [id] is
     * its [com.odininputmirror.domain.model.ControllerDevice.stableId], when it has one.
     */
    fun setManualInternalController(
        guid: String?,
        id: String? = null,
    )

    /**
     * Saves the picked external controller, or clears the pick when [guid] is null or blank. [id] is
     * its [com.odininputmirror.domain.model.ControllerDevice.stableId], when it has one.
     */
    fun setManualExternalController(
        guid: String?,
        name: String?,
        id: String? = null,
    )

    /**
     * Saves the four P1–P4 stable ids (normalized to length 4; blank = empty slot).
     * When [names] is non-null it is stored in parallel (same length rules); when null, existing
     * names are realigned to the new ids (kept when the id moves or stays, cleared when vacant).
     */
    fun setControllerSlotIds(
        ids: List<String>,
        names: List<String>? = null,
    )

    /**
     * Advance the config generation without changing a setting.
     *
     * Saving a mapping has to reach the running daemon, and the generation is what makes it look:
     * the supervisor pushes the config when the number it sees differs from the one stored here.
     */
    fun bumpConfigGeneration()

    fun setMasterEnabled(enabled: Boolean)

    fun setConnectDebounceMs(ms: Long)

    fun setDisconnectDebounceMs(ms: Long)

    fun setBluetoothReconnectEnabled(enabled: Boolean)

    fun setHookPackageNames(packages: List<String>)

    fun setAutoCloseAppNames(packages: List<String>)

    fun setSystemExtrasEnabled(enabled: Boolean)

    fun setEnabledSystemExtraIds(ids: List<String>)

    fun setSystemExtraChoices(choices: Map<String, String>)

    fun setSystemExtraNumbers(numbers: Map<String, Int>)

    fun setSetupCompleted(completed: Boolean)

    /**
     * Drop every saved setting and mapping so the next read returns
     * [com.odininputmirror.domain.model.MirrorSettings] defaults, stamped with this version's schema.
     * The master switch alone is written off in the same step, so no tick reads it on in between.
     */
    fun resetToDefaults()
}
