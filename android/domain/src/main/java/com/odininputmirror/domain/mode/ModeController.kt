package com.odininputmirror.domain.mode

import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PadMode

/**
 * Pure state machine for dock pad mode. Persistence and side effects (mirror start/stop, toasts)
 * live outside; this only answers which mode should be active for the current inputs.
 */
object ModeController {
    fun desiredMode(
        displayConnected: Boolean,
        preferredPadPresent: Boolean,
        controller: DockController,
    ): PadMode =
        when {
            !displayConnected || controller == DockController.BuiltIn -> PadMode.Handheld
            preferredPadPresent -> PadMode.TvPad
            else -> PadMode.Pending
        }
}
