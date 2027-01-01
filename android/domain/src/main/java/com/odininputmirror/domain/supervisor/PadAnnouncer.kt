package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.sameStableId

/** A controller that plays this dock: the player it is and the name it is shown by. */
data class PadPlayer(
    val stableId: String,
    val player: Int,
    val name: String,
    /** In percent; null when it reports none. */
    val battery: Int? = null,
)

/**
 * Decides when a controller joining or dropping during a dock session is announced by name.
 *
 * - The controllers there when the session starts are not announced one by one: "activated" covers them.
 * - A controller is gone only after [confirmMs] without it, so a blip, or the firmware swapping its
 *   device nodes, says nothing.
 * - Only a connection or a disconnection counts. A controller moved to another player, or taken off its
 *   player while it is still on, says nothing.
 * - Forwarding stops and starts as the last controller drops and the first one joins. The named notice
 *   covers that, so [allows] holds back "deactivated" and "activated" for it. [stopIsOverdue] says when
 *   forwarding has not come back although the controller has.
 * - A battery running low waits for a tick with nobody joining or dropping; see [LowBatteryWatch].
 */
class PadAnnouncer(
    private val confirmMs: Long = CONFIRM_MS,
    private val restartMs: Long = RESTART_MS,
) {
    sealed interface Notice {
        data class Joined(
            val name: String,
            val player: Int,
        ) : Notice

        data class Left(
            val name: String,
        ) : Notice

        data class Low(
            val name: String,
            val percent: Int,
        ) : Notice
    }

    private val lowBattery = LowBatteryWatch()

    private data class Pad(
        val stableId: String,
        // Null for one that plays nobody.
        val name: String?,
        val missingSinceMs: Long? = null,
    )

    // Null outside a session, and until its first look at the controllers.
    private var pads: List<Pad>? = null

    // "Deactivated" was held back, and nothing has been said or put right since.
    private var heldOff = false
    private var startExplained = false

    // Since when every controller is there again while forwarding, whose stop was held back, is not.
    private var stoppedSinceMs: Long? = null

    /** A controller has dropped and may yet be back. */
    val isWaiting: Boolean get() = pads.orEmpty().any { it.missingSinceMs != null }

    /** What to say given the [connected] controllers and the [players] among them. */
    fun observe(
        nowMs: Long,
        connected: List<String>,
        players: List<PadPlayer>,
    ): List<Notice> {
        fun nameOf(id: String) = players.firstOrNull { sameStableId(it.stableId, id) }?.name
        val before = pads
        if (before == null) {
            pads = connected.map { Pad(it, nameOf(it)) }
            return emptyList()
        }
        val notices = mutableListOf<Notice>()
        val kept =
            before.mapNotNull { pad ->
                val since = pad.missingSinceMs ?: nowMs
                when {
                    connected.any { sameStableId(it, pad.stableId) } -> Pad(pad.stableId, nameOf(pad.stableId))
                    pad.name == null -> null
                    nowMs - since < confirmMs -> pad.copy(missingSinceMs = since)
                    else -> {
                        notices += Notice.Left(pad.name)
                        null
                    }
                }
            }
        val new = connected.filter { id -> before.none { sameStableId(it.stableId, id) } }
        for (id in new) {
            val player = players.firstOrNull { sameStableId(it.stableId, id) } ?: continue
            notices += Notice.Joined(player.name, player.player)
            startExplained = true
        }
        pads = kept + new.map { Pad(it, nameOf(it)) }
        // With nobody left to play, the named notice said all there was to say.
        if (notices.any { it is Notice.Left } && pads.orEmpty().none { it.name != null }) heldOff = false
        return notices.ifEmpty { lowBattery.observe(players) }
    }

    /** Whether [notice] is still to be shown, given whether the mirror is running; call with null too. */
    fun allows(
        notice: MirrorStartAnnouncer.Notice?,
        mirrorRunning: Boolean,
    ): Boolean {
        val explained =
            when (notice) {
                MirrorStartAnnouncer.Notice.Off -> isWaiting
                MirrorStartAnnouncer.Notice.On -> startExplained || heldOff
                null -> false
            }
        if (notice == MirrorStartAnnouncer.Notice.Off && explained) heldOff = true
        if (mirrorRunning) {
            startExplained = false
            heldOff = false
        }
        return !explained
    }

    /** True once when the "deactivated" held back is due after all: forwarding has had [restartMs] to return. */
    fun stopIsOverdue(
        nowMs: Long,
        mirrorRunning: Boolean,
    ): Boolean {
        if (!heldOff || isWaiting || mirrorRunning) {
            stoppedSinceMs = null
            return false
        }
        val since = stoppedSinceMs ?: nowMs.also { stoppedSinceMs = it }
        if (nowMs - since < restartMs) return false
        heldOff = false
        stoppedSinceMs = null
        return true
    }

    /** The session ended. True when "deactivated" was held for a controller not yet said to be gone. */
    fun endSession(): Boolean {
        val owed = heldOff
        pads = null
        heldOff = false
        startExplained = false
        stoppedSinceMs = null
        return owed
    }

    /** How long until a dropped controller counts as gone; null when none is waited for. */
    fun nextCheckMs(nowMs: Long): Long? =
        pads
            .orEmpty()
            .mapNotNull { it.missingSinceMs }
            .minOfOrNull { (it + confirmMs - nowMs).coerceAtLeast(MIN_CHECK_MS) }

    companion object {
        const val CONFIRM_MS = 2_000L
        const val RESTART_MS = 10_000L
        private const val MIN_CHECK_MS = 100L
    }
}
