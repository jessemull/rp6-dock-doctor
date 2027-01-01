package com.odininputmirror.domain.model

/** Who the running daemon says plays which seat, by source path: Players 1 to 4, null for an empty seat. */
data class DaemonSeats(
    val paths: List<String?>,
    val playerOnePaused: Boolean,
)

/** The controllers of one mirror by the seat each fills, Player 1's included as slot 1. */
data class MirrorSeats(
    val pads: List<ExtraPadSlot>,
    /** Nobody plays Player 1 through the daemon; a controller in that seat is held but left to Android. */
    val playerOnePaused: Boolean,
) {
    val playerOne: ExtraPadSlot? get() = pads.firstOrNull { it.slot == 1 }
    val extraPads: List<ExtraPadSlot> get() = pads.filter { it.slot > 1 }.sortedBy { it.slot }

    /** The controller forwarded to the built-in pad, or null while Player 1 is paused. */
    val forwardedPlayerOne: ExtraPadSlot? get() = playerOne.takeUnless { playerOnePaused }
}

val MirrorRuntimeState.seats: MirrorSeats
    get() {
        val forwarded =
            source?.takeIf { it.isNotEmpty() }?.let { path ->
                ExtraPadSlot(
                    slot = 1,
                    source = path,
                    sourceGuid = sourceGuid,
                    sourceStableId = sourceStableId,
                    hideNodes = startedHideNodes,
                )
            }
        return MirrorSeats(
            pads = listOfNotNull(forwarded ?: pausedPlayerOne) + startedExtraPads,
            playerOnePaused = forwarded == null,
        )
    }

fun MirrorRuntimeState.withSeats(seats: MirrorSeats): MirrorRuntimeState {
    val forwarded = seats.forwardedPlayerOne
    return copy(
        source = forwarded?.source,
        sourceGuid = forwarded?.sourceGuid,
        sourceStableId = forwarded?.sourceStableId,
        startedHideNodes = forwarded?.hideNodes.orEmpty(),
        pausedPlayerOne = seats.playerOne.takeIf { seats.playerOnePaused },
        startedExtraPads = seats.extraPads,
    )
}

/**
 * This record with its controllers in the seats the daemon [reported], which is what tells a request
 * the daemon never carried out from one it did. A Dock Pad the daemon does not report keeps its seat
 * here: whether that one still runs is judged from the device list.
 */
fun MirrorRuntimeState.reseated(reported: DaemonSeats?): MirrorRuntimeState {
    if (reported == null) return this
    val recorded = seats.pads.associateBy { it.source }
    val placed =
        reported.paths.mapIndexedNotNull { index, path ->
            path?.let { (recorded[it] ?: return this).copy(slot = index + 1) }
        }
    val unreported =
        seats.extraPads.filter { pad -> placed.none { it.slot == pad.slot || it.source == pad.source } }
    return withSeats(MirrorSeats(placed + unreported, reported.playerOnePaused))
}
