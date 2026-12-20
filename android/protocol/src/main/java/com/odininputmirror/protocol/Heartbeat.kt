package com.odininputmirror.protocol

/**
 * What the daemon says in its heartbeat file. Liveness is the file's mtime, not its content; line 1
 * is a `CLOCK_MONOTONIC` timestamp, and every later line is `key value`.
 */
data class Heartbeat(
    /** Generation of the config the daemon is running; null before it reports one. */
    val generation: Long?,
) {
    fun encode(timestampMs: Long): String =
        buildString {
            append("$timestampMs\n")
            generation?.let { append("$GENERATION_KEY $it\n") }
        }

    companion object {
        const val GENERATION_KEY = "generation"

        /** Unknown keys are skipped, so a newer daemon's extra lines cost an older app nothing. */
        fun decode(text: String): Heartbeat {
            val fields =
                text
                    .lineSequence()
                    .drop(1)
                    .mapNotNull { line ->
                        val parts = line.trim().split(' ', limit = 2)
                        if (parts.size == 2) parts[0] to parts[1].trim() else null
                    }.toMap()
            return Heartbeat(generation = fields[GENERATION_KEY]?.toLongOrNull())
        }
    }
}
