package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.domain.model.seats
import com.odininputmirror.domain.model.selectPlayerOne

class ResolveAutoMirrorDecisionUseCase {
    /** Null when there is nothing to mirror: no built-in controller, or no pad that plays this dock. */
    operator fun invoke(
        devices: List<ControllerDevice>,
        settings: MirrorSettings,
        // What was last launched; compared with what the settings now ask for. Its extra pads are
        // the ones the daemon still runs.
        runtime: MirrorRuntimeState = MirrorRuntimeState(),
        mirrorRunning: Boolean,
        restartAllowed: Boolean = true,
        // Generation of the config the running daemon reports it has adopted; null when it hasn't
        // said yet (it has only just started) or cannot say (a daemon predating the ack).
        appliedGeneration: Long? = null,
        // False when the running daemon is an older build than the one the app now ships (the app
        // was updated under a running mirror). Only meaningful while [mirrorRunning].
        runningBinaryCurrent: Boolean = true,
        // The Retroid's own controls are Player 1 this dock, so only Players 2–4 are forwarded.
        builtInPlays: Boolean = false,
    ): AutoMirrorDecision? {
        val local = devices.firstOrNull { it.isInternal } ?: return null
        val external =
            runtime.seats.playerOne
                ?.takeIf { mirrorRunning }
                ?.let {
                    devices.heldPlayerOne(
                        it,
                        settings.controllerSlotIds,
                        settings.favoriteExternalId,
                        settings.manualExternalGuid,
                    )
                }
                ?: devices.selectPlayerOne(
                    local,
                    controllerSlotIds = settings.controllerSlotIds,
                    manualGuid = settings.manualExternalGuid,
                    manualName = settings.manualExternalName,
                    favoriteId = settings.favoriteExternalId,
                    manualId = settings.manualExternalId,
                )
        val playerOnePaused = builtInPlays || external == null
        val extras = extraPadsFor(devices, local, external, settings, runtime)
        if (playerOnePaused && extras.isEmpty()) return null

        // A daemon left over from before an app update is the right mirror running the wrong code:
        // whatever the update fixed in it would only arrive at the next dock. Restarting costs the
        // second of visible controller a restart always does, once per update.
        val current = mirrorRunning && runningBinaryCurrent
        val seats = rearranged(runtime.seats, external, extras, playerOnePaused)
        if (current && seats != null && runtime.writesTo(local)) return AutoMirrorDecision.Arrange(seats)

        val request = requestFor(external, local, settings, extras, builtInPlays)
        val samePlayerOne = current && isSamePlayerOne(runtime, local, request)
        // The daemon holds a paused Controller 1, so it cannot also add it as another player.
        val joined =
            joinedExtraPads(extras, runtime.startedExtraPads, devices)
                ?.takeUnless { pads -> pads.any { it.source == runtime.pausedPlayerOne?.source } }
        return when {
            // The daemon re-reads its options on demand, so a changed toggle needs a push, not a
            // restart — which is what spares the user the second of visible controller that
            // releasing the exclusive grab costs.
            samePlayerOne && joined?.isEmpty() == true -> runningOrStale(appliedGeneration, settings)
            samePlayerOne && joined != null -> AutoMirrorDecision.AddExtraPads(joined, extras)
            else -> launchDecision(request, mirrorRunning, restartAllowed)
        }
    }
}

/**
 * The connected controller [held] as Player 1, when the settings name none and any would do. Android
 * lists a controller in another place once it is hidden or shown, so picking the first one again
 * would have the players trade controllers on every look, and the screens name the wrong one.
 */
fun List<ControllerDevice>.heldPlayerOne(
    held: ExtraPadSlot,
    controllerSlotIds: List<String>,
    favoriteId: String?,
    manualGuid: String?,
): ControllerDevice? {
    val named =
        if (ControllerSlots.isConfigured(controllerSlotIds)) {
            ControllerSlots.playerOneId(controllerSlotIds)
        } else {
            favoriteId.orEmpty().ifBlank { manualGuid }
        }
    if (!named.isNullOrBlank()) return null
    val others = ControllerSlots.extraIds(controllerSlotIds).filter { it.isNotBlank() }
    return firstOrNull { device ->
        device.path == held.source && deviceMatchesExtra(device, held) && others.none { device.isFavorite(it) }
    }
}

/** The same pads are Players 2–4 whether or not Player 1 is forwarded, so none changes number. */
private fun extraPadsFor(
    devices: List<ControllerDevice>,
    local: ControllerDevice,
    playerOne: ControllerDevice?,
    settings: MirrorSettings,
    runtime: MirrorRuntimeState,
): List<ExtraPadSlot> =
    if (playerOne == null) {
        SlotAssigner.assignWithoutPlayerOne(devices, local, settings.controllerSlotIds)
    } else {
        SlotAssigner
            .assign(devices, local, playerOne, settings.controllerSlotIds, runtime.startedExtraPads)
            .extraPads
    }

private fun launchDecision(
    request: MirrorStartRequest,
    mirrorRunning: Boolean,
    restartAllowed: Boolean,
): AutoMirrorDecision =
    when {
        !restartAllowed -> AutoMirrorDecision.WaitingForRestartThrottle
        mirrorRunning -> AutoMirrorDecision.Restart(request)
        else -> AutoMirrorDecision.Start(request)
    }

private fun MirrorRuntimeState.writesTo(local: ControllerDevice) = target == local.path && targetGuid == local.guid

private fun isSamePlayerOne(
    runtime: MirrorRuntimeState,
    local: ControllerDevice,
    request: MirrorStartRequest,
): Boolean =
    runtime.source.orEmpty() == request.source &&
        runtime.sourceGuid == request.sourceGuid &&
        runtime.writesTo(local) &&
        // Only a node that should be hidden and was not is a reason to restart. The reverse — a
        // node hidden at start that is no longer asked for — is usually that very node, now out
        // of /dev because we hid it.
        request.hideNodes.all { it in runtime.startedHideNodes }

/** What the right mirror needs, by whether the daemon has adopted the current settings. */
private fun runningOrStale(
    appliedGeneration: Long?,
    settings: MirrorSettings,
): AutoMirrorDecision =
    when (appliedGeneration) {
        settings.configGeneration -> AutoMirrorDecision.Running
        // Silence is not staleness: a daemon that has not reported yet is one we have
        // nothing to correct. Pushing here would fire on every tick of the startup window.
        null -> AutoMirrorDecision.Running
        else -> AutoMirrorDecision.ApplyLiveSettings
    }

/**
 * Pads that joined since launch and can be added to the running daemon: an empty list when nothing
 * changed, null when a restart is needed (a connected pad moved slot, or lost its slot).
 */
internal fun joinedExtraPads(
    assigned: List<ExtraPadSlot>,
    started: List<ExtraPadSlot>,
    devices: List<ControllerDevice>,
): List<ExtraPadSlot>? {
    if (extraPadsStable(assigned, started, devices)) return emptyList()
    val assignedBySlot = assigned.associateBy { it.slot }
    for (had in started) {
        if (devices.none { deviceMatchesExtra(it, had) }) continue
        val want = assignedBySlot[had.slot] ?: return null
        if (!sameExtraIdentity(want, had) || want.hideNodes.toSet() != had.hideNodes.toSet()) return null
    }
    return assigned.filter { want ->
        val had = started.find { it.slot == want.slot }
        had == null || devices.none { deviceMatchesExtra(it, had) }
    }
}

/**
 * Whether the running daemon's extra slots still match what we want.
 *
 * Identity is [ExtraPadSlot.sourceStableId], or [ExtraPadSlot.sourceGuid] when no stable id was
 * stored. An event path alone is not identity: those numbers are reused after unplug. A disconnected
 * extra is not a restart: the native poll loop tears that slot down and keeps P1 and the other
 * extras. A newly joined pad makes this false; [joinedExtraPads] then hands it to the running daemon
 * with add-extra instead of restarting.
 */
internal fun extraPadsStable(
    assigned: List<ExtraPadSlot>,
    started: List<ExtraPadSlot>,
    devices: List<ControllerDevice>,
): Boolean {
    val assignedBySlot = assigned.associateBy { it.slot }
    for (startedSlot in started) {
        // Event paths recycle across reconnects; prefer stableId when present.
        val stillConnected = devices.any { deviceMatchesExtra(it, startedSlot) }
        if (!stillConnected) {
            continue
        }
        val want = assignedBySlot[startedSlot.slot]
        if (want == null ||
            !sameExtraIdentity(want, startedSlot) ||
            want.hideNodes.toSet() != startedSlot.hideNodes.toSet()
        ) {
            return false
        }
    }
    for (want in assigned) {
        val had = started.find { it.slot == want.slot }
        if (had == null ||
            !sameExtraIdentity(want, had) ||
            had.hideNodes.toSet() != want.hideNodes.toSet()
        ) {
            return false
        }
    }
    return true
}

internal fun deviceMatchesExtra(
    device: ControllerDevice,
    slot: ExtraPadSlot,
): Boolean {
    val stable = slot.sourceStableId
    if (!stable.isNullOrBlank()) {
        return sameStableId(device.stableId, stable)
    }
    val guid = slot.sourceGuid
    if (!guid.isNullOrBlank()) {
        return device.guid == guid
    }
    return false
}

private fun sameExtraIdentity(
    a: ExtraPadSlot,
    b: ExtraPadSlot,
): Boolean {
    val aStable = a.sourceStableId
    val bStable = b.sourceStableId
    if (!aStable.isNullOrBlank() && !bStable.isNullOrBlank()) {
        return sameStableId(aStable, bStable)
    }
    // One side missing a stable id must not fall through to the event path. A shared guid is the
    // only other identity a legacy row can carry.
    if (!aStable.isNullOrBlank() || !bStable.isNullOrBlank()) {
        return false
    }
    val aGuid = a.sourceGuid
    val bGuid = b.sourceGuid
    return !aGuid.isNullOrBlank() && aGuid == bGuid
}

sealed class AutoMirrorDecision {
    data object WaitingForRestartThrottle : AutoMirrorDecision()

    data object Running : AutoMirrorDecision()

    /**
     * The right mirror is running, but with options the user has since changed. Hand it the new
     * config instead of restarting it.
     */
    data object ApplyLiveSettings : AutoMirrorDecision()

    data class Start(
        val request: MirrorStartRequest,
    ) : AutoMirrorDecision()

    data class Restart(
        val request: MirrorStartRequest,
    ) : AutoMirrorDecision()

    /** The running daemon has the right controllers in the wrong seats: it moves them, no restart. */
    data class Arrange(
        val seats: MirrorSeats,
    ) : AutoMirrorDecision()

    /** Pads that joined a running daemon: added through its control fifo, no restart. */
    data class AddExtraPads(
        val joined: List<ExtraPadSlot>,
        val all: List<ExtraPadSlot>,
    ) : AutoMirrorDecision()
}
