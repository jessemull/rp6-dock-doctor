package com.odininputmirror.ui

import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.sameStableId

/** Assigned pads the mapping screen can switch to, plus Player 1 when that slot is still automatic. */
internal fun setupPadChoices(
    slotIds: List<String>,
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
    ownNames: Map<String, String> = emptyMap(),
): List<SetupPadChoice> {
    val slots = ControllerSlots.normalize(slotIds)
    val assignedDevices =
        slots.mapIndexedNotNull { index, id ->
            if (id.isBlank()) return@mapIndexedNotNull null
            val device = devices.firstOrNull { it.isFavorite(id) } ?: return@mapIndexedNotNull null
            (index + 1) to device
        }
    val livePlayerOne =
        playerOne?.takeIf { candidate ->
            candidate.path.isNotBlank() &&
                devices.any { device ->
                    device.path == candidate.path ||
                        (!candidate.stableId.isNullOrBlank() && device.isFavorite(candidate.stableId!!))
                }
        }
    val listed =
        if (assignedDevices.none { it.first == 1 } && livePlayerOne != null) {
            listOf(1 to livePlayerOne) + assignedDevices
        } else {
            assignedDevices
        }
    // Every connected pad counts, so a twin that has no slot still tells these apart.
    val labels =
        padLabels(
            (listed.map { it.second } + devices).mapNotNull { device -> device.stableId?.let { it to device.name } },
            ownNames,
        )
    return listed.map { (player, device) ->
        SetupPadChoice(
            player,
            labels[device.stableId] ?: device.name,
            device.mappingKey?.model()?.value,
            renameTarget(device.stableId, device.name, ownNames),
        )
    }
}

internal fun InputMirrorGraph.setupPadsNow(
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
): List<SetupPadChoice> =
    setupPadChoices(settingsRepository.getSettings().controllerSlotIds, devices, playerOne, padNames.all())

/** What the setup screen is open for: its player, mapping key, and the node read when undocked. */
internal data class SetupTarget(
    val player: Int,
    val name: String,
    val key: MappingKey,
    val source: String?,
    // The node whose layout Test and setup read. Present even while the mirror is running.
    val nodePath: String,
    // No mirror running: the pad is read through Android, and the handheld's controls navigate.
    val undocked: Boolean = false,
)

internal fun setupTargetFor(
    player: Int,
    graph: InputMirrorGraph,
    devices: List<ControllerDevice>,
    externalDevice: ControllerDevice?,
): SetupTarget? {
    if (player <= 1) {
        val device = externalDevice ?: return null
        val key = device.mappingKey ?: return null
        // A daemon running Players 2–4 only records an empty source: Player 1 is not forwarded then.
        val mirrored =
            graph.processRepository.isRunning() &&
                !graph.runtimeRepository
                    .getRuntime()
                    .source
                    .isNullOrEmpty()
        return if (mirrored) {
            SetupTarget(1, device.name, key, null, device.path)
        } else {
            SetupTarget(1, device.name, key, device.path, device.path, undocked = true)
        }
    }
    // The extras the last mirror started stay saved after it stops, so they only count while it runs.
    val running = graph.processRepository.isRunning()
    val extra =
        graph.runtimeRepository
            .getRuntime()
            .startedExtraPads
            .firstOrNull { it.slot == player }
            ?.takeIf { running }
    if (extra != null) {
        val device = forwardedSetupDevice(devices, extra)
        if (device == null) {
            AppLog.w(SETUP_PADS_TAG, "Setup for player $player: forwarded pad ${extra.source} is not listed")
        }
        return SetupTarget(
            player,
            device?.name ?: return null,
            device.mappingKey ?: return null,
            device.path,
            device.path,
        )
    }
    val id =
        ControllerSlots
            .normalize(graph.settingsRepository.getSettings().controllerSlotIds)
            .getOrNull(player - 1)
            ?.takeIf { it.isNotBlank() } ?: return null
    val device = devices.firstOrNull { it.isFavorite(id) }
    val key = device?.mappingKey
    if (key == null) {
        AppLog.w(SETUP_PADS_TAG, "Setup for player $player: no listed pad with a mapping key for its slot")
        return null
    }
    // Docked with no Dock Pad for it: the screen still edits the pad's remaps, which are keyed by
    // the pad, not the slot; nothing lights and Press to Map stays off until it is forwarding. With no
    // mirror at all, the pad is read through Android instead.
    return if (running) {
        SetupTarget(player, device.name, key, null, device.path)
    } else {
        SetupTarget(player, device.name, key, device.path, device.path, undocked = true)
    }
}

/** The listed pad a running extra is forwarding, matched by stable id rather than event path. */
internal fun forwardedSetupDevice(
    devices: List<ControllerDevice>,
    extra: ExtraPadSlot,
): ControllerDevice? {
    val id = extra.sourceStableId
    if (id.isNullOrBlank()) {
        return null
    }
    return devices.firstOrNull { sameStableId(it.stableId, id) }
}

/** The node this setup player is read through. Players 2–4 never fall back to Player 1's source. */
internal fun mappingSourceFor(
    target: SetupTarget,
    graph: InputMirrorGraph,
): String? {
    target.source?.let { return it }
    val runtime = graph.runtimeRepository.getRuntime()
    return if (target.player <= 1) {
        runtime.source
    } else {
        runtime.startedExtraPads.firstOrNull { it.slot == target.player }?.source
    }
}

private const val SETUP_PADS_TAG = "MirrorUi"
