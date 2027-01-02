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
 * - A battery running low waits until any other notice has had its time on screen, and while "activated"
 *   is still due: a new notice replaces the one shown. See [lowBatteries] and [LowBatteryWatch].
 */
class PadAnnouncer(
    private val confirmMs: Long = CONFIRM_MS,
    private val restartMs: Long = RESTART_MS,
    private val readMs: Long = READ_MS,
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
    private var players = emptyList<PadPlayer>()

    // Until when the last notice is being read.
    private var quietUntilMs = 0L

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
        this.players = players
        val before = pads
        if (before == null) {
            pads = connected.map { Pad(it, nameOf(it)) }
            onNotice(nowMs)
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
        if (notices.isNotEmpty()) onNotice(nowMs)
        return notices
    }

    /** A notice was shown at [nowMs], by this or by anything else that replaces what is on screen. */
    fun onNotice(nowMs: Long) {
        quietUntilMs = nowMs + readMs
    }

    /** The batteries to call low at the end of a tick, unless "activated" [isOnDue] or a notice is being read. */
    fun lowBatteries(
        nowMs: Long,
        isOnDue: Boolean,
    ): List<Notice.Low> {
        if (pads == null || isOnDue || nowMs < quietUntilMs) return emptyList()
        return lowBattery.observe(players).also { if (it.isNotEmpty()) onNotice(nowMs) }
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
        players = emptyList()
        heldOff = false
        startExplained = false
        stoppedSinceMs = null
        return owed
    }

    /** How long until a dropped controller counts as gone or a low battery can be said; null when neither waits. */
    fun nextCheckMs(nowMs: Long): Long? {
        val gone = pads.orEmpty().mapNotNull { it.missingSinceMs }.map { it + confirmMs }
        val low = listOf(quietUntilMs).filter { it > nowMs && lowBattery.hasNews(players) }
        return (gone + low).minOfOrNull { (it - nowMs).coerceAtLeast(MIN_CHECK_MS) }
    }

    companion object {
        const val CONFIRM_MS = 2_000L
        const val RESTART_MS = 10_000L

        /** A short pop-up is on screen for about two seconds, and takes a moment to come and go. */
        const val READ_MS = 4_000L
        private const val MIN_CHECK_MS = 100L
    }
}
