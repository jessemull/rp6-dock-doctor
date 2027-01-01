package com.odininputmirror.data

import java.io.File

/**
 * Whether the daemon behind [file] is still beating, from the `CLOCK_MONOTONIC` stamp on its first
 * line. The file's own time follows the wall clock, which can jump while the daemon runs.
 *
 * [uptimeNow] is that same clock, `SystemClock.uptimeMillis()`, read after the file so a beat written
 * meanwhile is not ahead of it. A stamp ahead of it was written before a reboot. An empty file means
 * the daemon has not beaten yet.
 */
internal fun isBeating(
    file: File,
    uptimeNow: () -> Long,
): Boolean = beatingText(file, uptimeNow) != null

/** What [file] says, or null when the daemon behind it is not beating; see [isBeating]. */
internal fun beatingText(
    file: File,
    uptimeNow: () -> Long,
): String? {
    val text =
        runCatching { file.readText() }
            // No file is the usual "not running"; one that is there but cannot be read is worth saying.
            .onFailure { if (file.exists()) AppLog.w("Heartbeat", "Could not read ${file.name}", it) }
            .getOrNull() ?: return null
    val stamp = heartbeatStamp(text) ?: return null
    return text.takeIf { uptimeNow() - stamp in 0L..HEARTBEAT_STALE_MS }
}

/** The time on a heartbeat's first line, or null when there is none. */
internal fun heartbeatStamp(text: String): Long? =
    text
        .lineSequence()
        .first()
        .trim()
        .toLongOrNull()
