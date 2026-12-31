package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.sameStableId

/**
 * The seats the controllers the daemon holds should move to, each keeping the nodes it was started with.
 * Null when they are right already, or when only a restart can get there: another controller is wanted,
 * or a seat would be filled or left empty.
 */
internal fun rearranged(
    held: MirrorSeats,
    playerOne: ControllerDevice?,
    extras: List<ExtraPadSlot>,
    playerOnePaused: Boolean,
): MirrorSeats? {
    if (extras.isEmpty()) return null
    val wantedPlayerOne =
        when {
            !playerOnePaused -> playerOne?.toSeat()
            // Not worth a restart: nobody plays the seat.
            held.playerOne == null -> null
            else -> playerOne?.toSeat() ?: held.playerOne
        }
    val wanted = listOfNotNull(wantedPlayerOne) + extras
    if (wanted.map { it.slot }.toSet() != held.pads.map { it.slot }.toSet()) return null
    val moved =
        wanted.map { want ->
            val pad = held.pads.firstOrNull { it.source == want.source && isSamePad(it, want) } ?: return null
            if (!pad.hideNodes.containsAll(want.hideNodes)) return null
            pad.copy(slot = want.slot)
        }
    val seats = MirrorSeats(moved, playerOnePaused)
    val changed = playerOnePaused != held.playerOnePaused || moved.toSet() != held.pads.toSet()
    return seats.takeIf { changed && moved.distinctBy { it.source }.size == moved.size }
}

internal fun ControllerDevice.toSeat() =
    ExtraPadSlot(
        slot = 1,
        source = path,
        sourceGuid = guid,
        sourceStableId = stableId,
        hideNodes = listOfNotNull(hideNodePath),
    )

/** For two pads already known to be on one node: a record without a stable id is held to its guid. */
private fun isSamePad(
    held: ExtraPadSlot,
    wanted: ExtraPadSlot,
): Boolean =
    if (held.sourceStableId.isNullOrBlank() || wanted.sourceStableId.isNullOrBlank()) {
        held.sourceGuid == wanted.sourceGuid
    } else {
        sameStableId(held.sourceStableId, wanted.sourceStableId)
    }
