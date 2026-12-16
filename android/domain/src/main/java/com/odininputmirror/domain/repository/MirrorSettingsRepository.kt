package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode

interface MirrorSettingsRepository {
    fun getSettings(): MirrorSettings
    fun saveStarted(request: MirrorStartRequest, startedAt: Long)
    fun setExpectedRunning(expectedRunning: Boolean)
    fun setHomeAsBackEnabled(enabled: Boolean)
    fun setComboHoldKillAppEnabled(enabled: Boolean)
    fun setVirtualMouseEnabled(enabled: Boolean)
    fun setAutoMirrorEnabled(enabled: Boolean)
    fun setManualInternalController(guid: String?)
    /**
     * Saves the picked external controller, or clears the pick when [guid] is null or blank. [id] is
     * its [com.odininputmirror.domain.model.ControllerDevice.stableId], when it has one.
     */
    fun setManualExternalController(guid: String?, name: String?, id: String? = null)

    /**
     * Saves P1 as [id] into controller slots (or clears slot 0). Prefer [setControllerSlotIds].
     * Kept so home pin / migration paths can update P1 without rewriting all four slots.
     */
    fun setFavoriteExternalController(id: String?, name: String?)

    /**
     * Saves the four P1–P4 stable ids (normalized to length 4; blank = empty slot).
     * When [names] is non-null it is stored in parallel (same length rules); when null, existing
     * names are realigned to the new ids (kept when the id moves or stays, cleared when vacant).
     */
    fun setControllerSlotIds(ids: List<String>, names: List<String>? = null)

    /**
     * Advance the config generation without changing a setting.
     *
     * Saving a mapping has to reach the running daemon, and the generation is what makes it look:
     * the supervisor pushes the config when the number it sees differs from the one stored here.
     */
    fun bumpConfigGeneration()

    fun setMasterEnabled(enabled: Boolean)

    fun setManualModeOverride(mode: PadMode?)

    /** Drops a dock-only manual mode pick when the external display goes away. */
    fun clearManualModeOverride()

    fun setConnectDebounceMs(ms: Long)
    fun setDisconnectDebounceMs(ms: Long)
    fun setPadPriorityIds(ids: List<String>)
    fun setRumbleEnabled(enabled: Boolean)
    fun setRumbleStrength(strength: Int)
    fun setHookPackageNames(packages: List<String>)
    fun setSystemExtrasEnabled(enabled: Boolean)
    fun setEnabledSystemExtraIds(ids: List<String>)

    fun setSetupCompleted(completed: Boolean)
}
