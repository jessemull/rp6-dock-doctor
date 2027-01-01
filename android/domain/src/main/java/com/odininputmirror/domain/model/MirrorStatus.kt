package com.odininputmirror.domain.model

data class MirrorStatus(
    val running: Boolean,
    val expectedRunning: Boolean,
    val source: String?,
    val target: String?,
    val sourceGuid: String?,
    val targetGuid: String?,
    val homeAsBack: Boolean,
    val selectR1Home: Boolean,
    val virtualMouse: Boolean,
    val selectL1Back: Boolean,
    val dockController: DockController = DockController.External,
    val docked: Boolean,
    val manualInternalGuid: String?,
    val manualInternalId: String? = null,
    val manualExternalGuid: String? = null,
    val manualExternalName: String? = null,
    val manualExternalId: String? = null,
    val favoriteExternalId: String? = null,
    val favoriteExternalName: String? = null,
    val controllerSlotIds: List<String> = ControllerSlots.empty(),
    val masterEnabled: Boolean = true,
    /** Settings written by a newer app version: forwarding and extras are held until a reset. */
    val settingsTooNew: Boolean = false,
    /**
     * The nodes the running daemon holds: Player 1's, also while the Retroid's controls play, and each
     * Dock Pad's. Empty while stopped.
     */
    val forwardedSources: List<String> = emptyList(),
    /** The controller the running daemon holds as Player 1, also while the Retroid's controls play. */
    val heldPlayerOne: ExtraPadSlot? = null,
    /** The Dock Pads the running daemon was started with, each with its player number. */
    val extraPads: List<ExtraPadSlot> = emptyList(),
    /** What only the supervisor knows; null until it has published. */
    val supervisor: SupervisorView? = null,
)

/** The supervisor's own verdicts, carried on every status so a refresh cannot drop them. */
data class SupervisorView(
    val padMode: PadMode,
    /** Docked with the master on: the per-dock switch and the notification action apply. */
    val inDockSession: Boolean = false,
    /** The per-dock switch, when it differs from the setting; cleared when the dock session ends. */
    val sessionChoice: DockController? = null,
    /** The bundled daemon itself reports another protocol: forwarding is held until the app is reinstalled. */
    val daemonIncompatible: Boolean = false,
    /** The last launch failed and is waiting to be retried. */
    val startFailed: Boolean = false,
)
