package com.odininputmirror.domain.supervisor

/**
 * A dock session runs while a display is docked and RP6 Dock Doctor is on. Extras, Auto-Close and
 * the dock notices follow it, not the controller mode: a pad dropping or a switch to the built-in
 * controller changes only what is forwarded.
 */
enum class DockSessionStart {
    /** The display was just docked. The only start that closes emulators and posts the dock notice. */
    Docked,

    /** Turned on while already docked. */
    TurnedOn,

    /** The first tick of this process found a dock: a restart, update or boot while docked. */
    Resumed,
}

enum class DockSessionEnd {
    /** The display was undocked. The only end that closes emulators and posts the undock notice. */
    Undocked,

    /** Turned off, or reset, while still docked. Extras go back; nothing is closed. */
    TurnedOff,
}

/** Tracks the session across ticks and names each edge. */
internal class DockSessionTracker {
    private var active: Boolean? = null
    private var lastDocked: Boolean? = null

    sealed interface Edge {
        data class Started(
            val reason: DockSessionStart,
        ) : Edge

        data class Ended(
            val reason: DockSessionEnd,
        ) : Edge
    }

    val isActive: Boolean get() = active == true

    /** [restarted]: the app was turned off, or reset, since the last call, which undid the session. */
    fun observe(
        docked: Boolean,
        masterEnabled: Boolean,
        restarted: Boolean = false,
    ): Edge? {
        val now = docked && masterEnabled
        val previous = active
        val wasDocked = lastDocked
        active = now
        lastDocked = docked
        return when {
            restarted && previous == true && now -> Edge.Started(DockSessionStart.TurnedOn)
            previous == null -> if (now) Edge.Started(DockSessionStart.Resumed) else null
            !previous && now ->
                Edge.Started(
                    if (wasDocked ==
                        false
                    ) {
                        DockSessionStart.Docked
                    } else {
                        DockSessionStart.TurnedOn
                    },
                )
            previous && !now -> Edge.Ended(if (!docked) DockSessionEnd.Undocked else DockSessionEnd.TurnedOff)
            else -> null
        }
    }
}
