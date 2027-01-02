package com.odininputmirror.domain.supervisor

/**
 * Decides when the supervisor tells the user the mirror went on or off.
 *
 * Drives a separate toast notice, evaluated once per tick AFTER the tick has acted:
 *
 * - "On" when a launch this supervisor made leaves the mirror running. A daemon found already
 *   running (the app was updated, the process was recycled) is not a new connection, but it is
 *   on, so a later restart (a controller joining) is not announced either.
 * - "Off" when the mirror is not running at the end of a tick and "on" was the last thing said.
 *   A daemon that died on its own and was relaunched in the same tick never reads as off.
 * - Every change is announced immediately; deferring notices would swallow a quick off-then-on and
 *   make toasts feel random. Spam is bounded elsewhere — the start gate caps relaunches, the
 *   caller replaces the toast on screen rather than queueing, and Android rate-limits toasts.
 */
class MirrorStartAnnouncer {
    enum class Notice { On, Off }

    private var launched = false
    private var shownOn = false

    /** A launch whose "on" has yet to be said. */
    val isOnDue: Boolean get() = launched && !shownOn

    fun onLaunch(delivered: Boolean) {
        if (delivered) {
            launched = true
        }
    }

    /** The notice to show now, if any, given whether the mirror is running at the end of a tick. */
    fun next(mirrorRunning: Boolean): Notice? {
        if (mirrorRunning) {
            val announce = launched && !shownOn
            launched = false
            shownOn = true
            return if (announce) Notice.On else null
        }
        launched = false
        if (!shownOn) {
            return null
        }
        shownOn = false
        return Notice.Off
    }
}
