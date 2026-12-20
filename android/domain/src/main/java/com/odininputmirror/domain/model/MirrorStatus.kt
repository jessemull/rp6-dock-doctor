package com.odininputmirror.domain.model

data class MirrorStatus(
    val running: Boolean,
    val expectedRunning: Boolean,
    val source: String?,
    val target: String?,
    val sourceGuid: String?,
    val targetGuid: String?,
    val homeAsBack: Boolean,
    val comboHoldKillApp: Boolean,
    val virtualMouse: Boolean,
    val autoMirrorEnabled: Boolean,
    val docked: Boolean,
    val manualInternalGuid: String?,
    val manualExternalGuid: String? = null,
    val manualExternalName: String? = null,
    val manualExternalId: String? = null,
    val favoriteExternalId: String? = null,
    val favoriteExternalName: String? = null,
    val controllerSlotIds: List<String> = ControllerSlots.empty(),
    /** Stored TV/Handheld preference; survives undock so the Dock toggle can be set ahead of time. */
    val manualModeOverride: PadMode? = null,
    val masterEnabled: Boolean = true,
    /** Settings written by a newer app version: forwarding and extras are held until a reset. */
    val settingsTooNew: Boolean = false,
    /** What only the supervisor knows; null until it has published. */
    val supervisor: SupervisorView? = null,
)

/** The supervisor's own verdicts, carried on every status so a refresh cannot drop them. */
data class SupervisorView(
    val padMode: PadMode,
    /** The bundled daemon itself reports another protocol: forwarding is held until the app is reinstalled. */
    val daemonIncompatible: Boolean = false,
)
