package com.odininputmirror.data

import java.io.File

/**
 * Whether the daemon behind [file] is still beating, from the `CLOCK_MONOTONIC` stamp on its first
 * line. The file's own time follows the wall clock, which can jump while the daemon runs.
 *
 * [uptimeMs] is that same clock, `SystemClock.uptimeMillis()`. A stamp ahead of it was written
 * before a reboot. An empty file means the daemon has not beaten yet.
 */
internal fun isBeating(
    file: File,
    uptimeMs: Long,
): Boolean {
    val stamp =
        runCatching { file.useLines { it.firstOrNull() } }.getOrNull()?.trim()?.toLongOrNull() ?: return false
    return uptimeMs - stamp in 0L..HEARTBEAT_STALE_MS
}
