package com.odininputmirror.domain.model

data class MirrorStartRequest(
    val source: String,
    val target: String,
    val homeAsBack: Boolean,
    val selectR1Home: Boolean,
    val sourceGuid: String? = null,
    val targetGuid: String? = null,
    // Bluetooth MAC or USB serial of the grabbed source, when the pad reports one.
    val sourceStableId: String? = null,
    val virtualMouse: Boolean = false,
    val selectL1Back: Boolean = false,
    // The target is a built-in pad in a Nintendo-layout mode: the daemon swaps A/B and X/Y.
    val nintendoLayout: Boolean = false,
    // /dev/input nodes the daemon unlinks at startup (hiding them from the framework) and restores
    // on exit — the external controller's framework-visible node. Empty when none was resolved.
    val hideNodes: List<String> = emptyList(),
    // Players 2–4: grabbed externals forwarded to uinput "Dock Pad N" devices in the same daemon.
    val extraPads: List<ExtraPadSlot> = emptyList(),
    // The controller's captured mapping, resolved from its real identity by the caller. Empty means
    // "no correction", which is what every controller gets until someone runs the wizard.
    val mapping: ControllerMapping = ControllerMapping(),
    // Each Dock Pad's table, by player number (2–4), resolved the same way for that slot's pad.
    val extraMappings: Map<Int, ControllerMapping> = emptyMap(),
    // Generation of the settings snapshot the options above were read from. Written into the
    // daemon's config with them, so the generation the daemon acknowledges always describes the
    // flags it actually got; a toggle saved while the launch was in flight then shows up as a newer
    // generation and is pushed on the next tick instead of being silently acknowledged.
    val configGeneration: Long = 0L,
    // False when nobody plays Player 1 through the daemon: [source] is empty and only [extraPads] run.
    val playerOne: Boolean = true,
    // Controller 1 while the Retroid's controls play: held but left to Android, so that switching back
    // needs no restart. Only with [playerOne] false.
    val pausedPlayerOne: ExtraPadSlot? = null,
)
