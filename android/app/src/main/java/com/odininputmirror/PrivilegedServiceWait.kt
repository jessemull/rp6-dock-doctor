package com.odininputmirror

import com.odininputmirror.domain.model.PrivilegedServiceStatus
import kotlinx.coroutines.delay

/**
 * Waits for the privileged service. False when this device does not have it or refuses the app.
 *
 * A service that does not answer is asked again for as long as it takes: it may be restarting. A
 * missing one is asked a few times, since it may not be registered yet just after boot.
 */
internal suspend fun awaitPrivilegedService(
    status: () -> PrivilegedServiceStatus,
    onWaiting: () -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
): Boolean {
    var waitMs = FIRST_WAIT_MS
    var absent = 0
    while (true) {
        when (status()) {
            PrivilegedServiceStatus.Available -> return true
            PrivilegedServiceStatus.AccessDenied -> return false
            PrivilegedServiceStatus.Absent -> if (++absent >= ABSENT_TRIES) return false
            PrivilegedServiceStatus.Unresponsive -> absent = 0
        }
        onWaiting()
        pause(waitMs)
        waitMs = (waitMs * 2).coerceAtMost(MAX_WAIT_MS)
    }
}

internal const val ABSENT_TRIES = 5
private const val FIRST_WAIT_MS = 2_000L

// Well under the stall watchdog's limit.
internal const val MAX_WAIT_MS = 60_000L
