package com.odininputmirror.domain.model

data class MirrorSettings(
    // Master off: when false the supervisor stands down completely (no mirror, no hooks).
    val masterEnabled: Boolean = true,
    val homeAsBack: Boolean = false,
    val selectR1Home: Boolean = true,
    val virtualMouse: Boolean = false,
    val selectL1Back: Boolean = true,
    // What plays while docked. A per-dock switch from the notification or tile lives in the
    // supervisor, not here, and ends with the dock.
    val dockController: DockController = DockController.External,
    val manualInternalGuid: String? = null,
    // The picked built-in pad's [ControllerDevice.stableId], when it had one. The guid is only
    // vendor:product, and the RP6 built-in pad shares 2022:3001 with a firmware twin, so the id
    // is matched first. Null for a pick saved before it was recorded.
    val manualInternalId: String? = null,
    // The external controller the user picked. Null means "first other controller".
    val manualExternalGuid: String? = null,
    // The picked controller's name. The guid is only vendor:product, and some handhelds publish a
    // device of their own on the same id as a republished pad (the RP5's virtual mouse shares
    // 2022:3001 with every external pad's twin), so the name is what tells them apart. Null for a
    // pick saved before names were recorded: it then matches on the guid alone.
    val manualExternalName: String? = null,
    // The picked controller's [ControllerDevice.stableId], when it had one. Neither guid nor name
    // survives the firmware twinning or untwinning a pad (its guid flips between the twin's 2020:0111
    // and the pad's own vendor:product), and two pads of one model share both; this does survive and
    // does tell them apart, so it is matched first. Null for a pick saved before it was recorded.
    val manualExternalId: String? = null,
    // Advances every time a live option changes. The running daemon echoes the generation it has
    // actually adopted in its heartbeat, so comparing the two says whether a toggle has taken
    // effect — which is what lets a settings change reach the daemon without restarting it.
    val configGeneration: Long = 0L,
    // P1–P4 [ControllerDevice.stableId] values (exactly four; "" = empty). Source of truth for
    // assignment and BT allowlist after Controllers setup. Assigned Controllers 2–4 stay a hard
    // allowlist. An empty Controller 1 auto-picks a connected pad that is not reserved for those
    // extras. Clearing every slot returns to discovery.
    val controllerSlotIds: List<String> = ControllerSlots.empty(),
    // Friendly names parallel to [controllerSlotIds] so an assigned pad still shows its label while
    // away (offline). Blank when the slot is empty or the name was never recorded.
    val controllerSlotNames: List<String> = ControllerSlots.empty(),
    // Derived: the P1 id, controllerSlotIds[0].
    val favoriteExternalId: String? = null,
    // Display name for P1 while that pad is away (Controllers / home waiting copy).
    // Kept in sync with controllerSlotNames[0] when slots are written.
    val favoriteExternalName: String? = null,
    // How long to wait after the last display event before acting (see InputMirrorSupervisorService).
    val connectDebounceMs: Long = 300L,
    val disconnectDebounceMs: Long = 750L,
    // Whether a pad that drops while docked may restart Bluetooth, which drops every device briefly.
    val bluetoothReconnect: Boolean = true,
    // Derived: slots 2–4 that are assigned, in order.
    val padPriorityIds: List<String> = emptyList(),
    // Packages DockPadHookOrchestrator allows HookRunner to force-stop or launch.
    val hookPackageNames: List<String> = emptyList(),
    // The apps listed on Auto-Close; hookPackageNames holds the ones switched on.
    val autoCloseAppNames: List<String> = emptyList(),
    val systemExtrasEnabled: Boolean = false,
    val enabledSystemExtraIds: List<String> = emptyList(),
    // The option picked for each extra that has a list of them. One left out matches the handheld.
    val systemExtraChoices: Map<String, String> = emptyMap(),
    val systemExtraNumbers: Map<String, Int> = emptyMap(),
    /** First-run Controllers wizard finished or skipped. */
    val setupCompleted: Boolean = false,
) {
    companion object {
        /** The longest [connectDebounceMs] or [disconnectDebounceMs]: a longer one only looks broken. */
        const val MAX_DEBOUNCE_MS = 5_000L
    }
}
