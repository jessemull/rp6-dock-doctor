package com.odininputmirror.domain.model

data class MirrorSettings(
    // Master off: when false the supervisor stands down completely (no mirror, no hooks).
    val masterEnabled: Boolean = true,
    val source: String? = null,
    val target: String? = null,
    val sourceGuid: String? = null,
    val targetGuid: String? = null,
    val homeAsBack: Boolean = false,
    val comboHoldKillApp: Boolean = false,
    val virtualMouse: Boolean = false,
    val autoMirrorEnabled: Boolean = true,
    val expectedRunning: Boolean = false,
    // elapsedRealtime when this mirror was launched, not wall clock. Starting grace compares it to
    // a monotonic clock so a backward clock step cannot report the daemon alive with no heartbeat.
    // 0 means unset (no grace).
    val startedAt: Long = 0L,
    val manualInternalGuid: String? = null,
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
    // Derived / legacy: P1 id from controllerSlotIds[0] (or pre-migration favourite). Prefer slots.
    val favoriteExternalId: String? = null,
    // Display name for P1 while that pad is away (Controllers / home waiting copy).
    // Kept in sync with controllerSlotNames[0] when slots are written.
    val favoriteExternalName: String? = null,
    // The nodes the running mirror was told to hide. A mirror on the right pad but hiding the wrong
    // set (the firmware twinned or untwinned it meanwhile) still has to be restarted.
    val startedHideNodes: List<String> = emptyList(),
    // Extra player slots the running daemon was launched with (slot, source path, hide nodes).
    val startedExtraPads: List<ExtraPadSlot> = emptyList(),
    // How long to wait after the last display event before acting (see InputMirrorSupervisorService).
    val connectDebounceMs: Long = 300L,
    val disconnectDebounceMs: Long = 750L,
    // Manual TV/handheld choice. Survives undock so the Dock toggle can be set ahead of time.
    val manualModeOverride: PadMode? = null,
    // Legacy soft-priority list (pre-Controllers). Still read for migration; assignment uses
    // controllerSlotIds. Kept populated from slots 1–3 on write for older diagnostics strings.
    val padPriorityIds: List<String> = emptyList(),
    val rumbleEnabled: Boolean = true,
    val rumbleStrength: Int = 100,
    // Packages DockPadHookOrchestrator allows HookRunner to force-stop or launch.
    val hookPackageNames: List<String> = emptyList(),
    val systemExtrasEnabled: Boolean = false,
    val enabledSystemExtraIds: List<String> = emptyList(),
    /** First-run Controllers wizard finished or skipped. */
    val setupCompleted: Boolean = false,
)
