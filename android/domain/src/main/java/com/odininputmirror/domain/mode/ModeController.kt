package com.odininputmirror.domain.mode

import com.odininputmirror.domain.model.PadMode

/**
 * Pure state machine for dock pad mode. Persistence (manual override, debounce timings) and side
 * effects (mirror start/stop, toasts) live outside; this only answers which mode should be active
 * for the current inputs.
 */
object ModeController {
    fun desiredMode(
        displayConnected: Boolean,
        preferredPadPresent: Boolean,
        manualForceTvPad: Boolean,
        manualForceHandheld: Boolean,
        autoEnabled: Boolean,
    ): PadMode {
        if (!displayConnected) {
            return PadMode.Handheld
        }
        if (manualForceHandheld) {
            return PadMode.Handheld
        }
        if (manualForceTvPad) {
            return if (preferredPadPresent) PadMode.TvPad else PadMode.Pending
        }
        if (!autoEnabled) {
            return PadMode.Handheld
        }
        return if (preferredPadPresent) PadMode.TvPad else PadMode.Pending
    }

    fun manualForceFlags(manualModeOverride: PadMode?): Pair<Boolean, Boolean> = when (manualModeOverride) {
        PadMode.TvPad -> true to false
        PadMode.Handheld -> false to true
        PadMode.Pending, null -> false to false
    }

    /**
     * Manual override after a toggle from the *effective* mode (tile / in-app), not the stored
     * override. TV/Pending → force handheld; handheld → force TV pad.
     */
    fun toggledManualOverride(effectiveMode: PadMode): PadMode = when (effectiveMode) {
        PadMode.TvPad, PadMode.Pending -> PadMode.Handheld
        PadMode.Handheld -> PadMode.TvPad
    }
}