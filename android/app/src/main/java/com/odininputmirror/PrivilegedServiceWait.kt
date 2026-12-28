package com.odininputmirror

import com.odininputmirror.domain.model.PrivilegedServiceStatus
import kotlinx.coroutines.delay

/**
 * Waits for the privileged service and returns what it was last: available, or why it was given up on,
 * which is that this device does not have it, refuses the app, or it has not answered for
 * [MAX_UNRESPONSIVE_MS].
 *
 * A service that does not answer may be restarting, so it is asked again for a while, but not for
 * ever: one that never answers would pin a notification. A missing one is asked a few times, since it
 * may not be registered yet just after boot.
 */
internal suspend fun awaitPrivilegedService(
    status: () -> PrivilegedServiceStatus,
    onWaiting: () -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
): PrivilegedServiceStatus {
    var waitMs = FIRST_WAIT_MS
    var absent = 0
    var waitedMs = 0L
    while (true) {
        val last = status()
        val giveUp =
            when (last) {
                PrivilegedServiceStatus.Available, PrivilegedServiceStatus.AccessDenied -> true
                PrivilegedServiceStatus.Absent -> ++absent >= ABSENT_TRIES
                PrivilegedServiceStatus.Unresponsive -> {
                    absent = 0
                    waitedMs >= MAX_UNRESPONSIVE_MS
                }
            }
        if (giveUp) return last
        onWaiting()
        pause(waitMs)
        waitedMs += waitMs
        waitMs = (waitMs * 2).coerceAtMost(MAX_WAIT_MS)
    }
}

internal const val ABSENT_TRIES = 5
private const val FIRST_WAIT_MS = 2_000L

// Well under the stall watchdog's limit.
internal const val MAX_WAIT_MS = 60_000L

// Longer than the 15 minutes the probe can cache an unanswered verdict for.
internal const val MAX_UNRESPONSIVE_MS = 30 * 60_000L
