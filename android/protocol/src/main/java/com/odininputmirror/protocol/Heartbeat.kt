package com.odininputmirror.protocol

/** Layout of the heartbeat body; `HEARTBEAT_FORMAT` in input_mirror.c. */
const val HEARTBEAT_FORMAT = 1

/**
 * What the daemon says in its heartbeat file. Line 1 is a `CLOCK_MONOTONIC`
 * timestamp, which is how the app tells the daemon is alive, and every later line is `key value`.
 */
data class Heartbeat(
    /** Generation of the config the daemon is running; null before it reports one. */
    val generation: Long?,
    /** Null for a daemon from before the handshake, which never wrote one. */
    val protocol: Int? = null,
    val format: Int? = null,
    /** The control-fifo commands beyond `reload` the daemon names; only shown in diagnostics. */
    val capabilities: Set<String> = emptySet(),
    /** Who plays which seat now; null when the daemon does not say. */
    val players: PlayerSeats? = null,
) {
    /** Whether this app may talk to the daemon at all. A missing protocol line is a mismatch. */
    val speaksOurProtocol: Boolean get() = protocol == PROTOCOL_VERSION && format == HEARTBEAT_FORMAT

    fun encode(timestampMs: Long): String =
        buildString {
            append("$timestampMs\n")
            format?.let { append("$FORMAT_KEY $it\n") }
            protocol?.let { append("$PROTOCOL_KEY $it\n") }
            generation?.let { append("$GENERATION_KEY $it\n") }
            if (protocol != null) append("$CAPABILITIES_KEY ${capabilities.joinToString(" ")}\n")
            players?.let { append("$PLAYERS_KEY ${it.wire}\n") }
        }

    companion object {
        const val FORMAT_KEY = "format"
        const val PROTOCOL_KEY = "protocol"
        const val GENERATION_KEY = "generation"
        const val CAPABILITIES_KEY = "capabilities"
        const val PLAYERS_KEY = "players"

        /** Unknown keys are skipped, so a newer daemon's extra lines cost an older app nothing. */
        fun decode(text: String): Heartbeat {
            val fields =
                text
                    .lineSequence()
                    .drop(1)
                    .mapNotNull { line ->
                        val parts = line.trim().split(' ', limit = 2)
                        if (parts[0].isNotEmpty()) parts[0] to parts.getOrElse(1) { "" }.trim() else null
                    }.toMap()
            return Heartbeat(
                generation = fields[GENERATION_KEY]?.toLongOrNull(),
                protocol = fields[PROTOCOL_KEY]?.toIntOrNull(),
                format = fields[FORMAT_KEY]?.toIntOrNull(),
                capabilities =
                    fields[CAPABILITIES_KEY]
                        ?.split(' ')
                        ?.filter { it.isNotEmpty() }
                        ?.toSet()
                        .orEmpty(),
                players = fields[PLAYERS_KEY]?.let(PlayerSeats::decode),
            )
        }
    }
}
