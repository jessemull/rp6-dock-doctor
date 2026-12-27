package com.odininputmirror.protocol

/** Layout of the heartbeat body; `HEARTBEAT_FORMAT` in input_mirror.c. */
const val HEARTBEAT_FORMAT = 1

/**
 * Control-fifo commands a daemon advertises beyond `reload`. Protocol 4 names capture, monitor,
 * raw-monitor, pads-only, add-extra, slot-capture and slot-mapping. The handshake keeps a daemon
 * only when it speaks this protocol.
 */
object Capability {
    const val CAPTURE = "capture"
    const val MONITOR = "monitor"
    const val RUMBLE = "rumble"

    /**
     * Monitor mode also writes each event as read from the controller, before mapping, as
     * `in TYPE CODE VALUE`: the setup screen navigates from those.
     */
    const val RAW_MONITOR = "raw-monitor"

    /** The daemon can run Players 2–4 with no Player 1 (`--no-primary`). */
    const val PADS_ONLY = "pads-only"

    /** The daemon takes [ControlCommand.AddExtra], so a joining pad needs no restart. */
    const val ADD_EXTRA = "add-extra"

    /** The daemon takes [ControlCommand.SlotCapture] and [ControlCommand.SlotMonitor] for Players 2–4. */
    const val SLOT_CAPTURE = "slot-capture"

    /** The daemon applies [DaemonConfig.extraBindings] to Dock Pads 2–4. */
    const val SLOT_MAPPING = "slot-mapping"
}

/**
 * What the daemon says in its heartbeat file. Liveness is the file's mtime, not its content; line 1
 * is a `CLOCK_MONOTONIC` timestamp, and every later line is `key value`.
 */
data class Heartbeat(
    /** Generation of the config the daemon is running; null before it reports one. */
    val generation: Long?,
    /** Null for a daemon from before the handshake, which never wrote one. */
    val protocol: Int? = null,
    val format: Int? = null,
    val capabilities: Set<String> = emptySet(),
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
        }

    companion object {
        const val FORMAT_KEY = "format"
        const val PROTOCOL_KEY = "protocol"
        const val GENERATION_KEY = "generation"
        const val CAPABILITIES_KEY = "capabilities"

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
            )
        }
    }
}
