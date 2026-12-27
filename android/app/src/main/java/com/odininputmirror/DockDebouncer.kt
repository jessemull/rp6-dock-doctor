package com.odininputmirror

/**
 * The dock verdict the supervisor acts on. A raw reading replaces it only once it has held for the
 * delay that belongs to its direction, so an HDMI link that drops and returns never stops the mirror.
 * The first reading is taken as it is.
 *
 * Fed from the display listener, which marks when a change began, and from every supervisor tick.
 */
internal class DockDebouncer {
    private var verdict: Boolean? = null

    // When the reading that differs from [verdict] was first seen; null while they agree.
    private var changedAtMs: Long? = null

    /** Note a raw reading without deciding anything. */
    @Synchronized
    fun observe(
        docked: Boolean,
        nowMs: Long,
    ) {
        if (docked == verdict) {
            changedAtMs = null
        } else if (changedAtMs == null) {
            changedAtMs = nowMs
        }
    }

    /** The verdict after this reading. */
    @Synchronized
    fun verdict(
        docked: Boolean,
        nowMs: Long,
        connectDelayMs: Long,
        disconnectDelayMs: Long,
    ): Boolean {
        val current = verdict ?: return docked.also { verdict = it }
        observe(docked, nowMs)
        val since = changedAtMs ?: return current
        if (nowMs - since < if (docked) connectDelayMs else disconnectDelayMs) return current
        verdict = docked
        changedAtMs = null
        return docked
    }
}
