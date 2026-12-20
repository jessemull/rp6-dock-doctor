package com.odininputmirror.protocol

/**
 * One node a daemon unlinked and still owes a restore, as `hide_nodes.c` records it:
 * `path maj min twin_vendor_hex mode_octal uid gid selinux_or_-`. Lines from older daemons stop
 * after `min` or `twin_vendor_hex`; the missing fields read as 0 / null.
 */
data class HiddenNode(
    val path: String,
    val major: Int,
    val minor: Int,
    val twinVendor: Int = 0,
    val mode: Int = 0,
    val uid: Int = 0,
    val gid: Int = 0,
    val selinux: String? = null,
) {
    fun encode(): String =
        "$path $major $minor ${twinVendor.toString(16)} ${mode.toString(8)} $uid $gid ${selinux ?: "-"}"
}

/**
 * The hidden-state file (`input_mirror.hidden`): a [HEADER] line naming the version, then one node per
 * line. A file without the header is from before it and reads as [VERSION].
 */
data class HiddenState(
    val nodes: List<HiddenNode>,
    /** Lines that did not parse. The daemon keeps such a file as `.corrupt-<time>` rather than lose them. */
    val unreadableLines: Int = 0,
    /**
     * The version the file declares. Any other than [VERSION] is not read: [nodes] is empty, and the
     * daemon keeps the file as `.future-<time>` without acting on it.
     */
    val version: Int = VERSION,
) {
    val isSupported: Boolean get() = version == VERSION

    fun encode(): String = "$HEADER $version\n" + nodes.joinToString("") { "${it.encode()}\n" }

    companion object {
        const val HEADER = "# input_mirror hidden-state"
        const val VERSION = 1

        fun decode(text: String): HiddenState {
            val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
            val declared = lines.firstOrNull()?.let(::headerVersion)
            if (declared != null && declared != VERSION) return HiddenState(emptyList(), version = declared)
            var unreadable = 0
            val nodes =
                lines
                    .drop(if (declared == null) 0 else 1)
                    .asSequence()
                    .mapNotNull { line ->
                        decodeNode(line).also { if (it == null) unreadable++ }
                    }.toList()
            return HiddenState(nodes, unreadable)
        }

        // null when the line is not a header; -1 when it is one without a readable version.
        private fun headerVersion(line: String): Int? {
            if (!line.startsWith("$HEADER ")) return null
            return line
                .removePrefix("$HEADER ")
                .trim()
                .toIntOrNull()
                ?.takeIf { it > 0 } ?: -1
        }

        private fun decodeNode(line: String): HiddenNode? {
            val f = line.trim().split(' ').filter { it.isNotEmpty() }
            if (f.size < 3) return null
            val major = f[1].toIntOrNull() ?: return null
            val minor = f[2].toIntOrNull() ?: return null
            val full = f.size >= 7
            return HiddenNode(
                path = f[0],
                major = major,
                minor = minor,
                twinVendor = f.getOrNull(3)?.toIntOrNull(16) ?: 0,
                mode = if (full) f[4].toIntOrNull(8) ?: return null else 0,
                uid = if (full) f[5].toIntOrNull() ?: return null else 0,
                gid = if (full) f[6].toIntOrNull() ?: return null else 0,
                selinux = f.getOrNull(7)?.takeIf { it != "-" },
            )
        }
    }
}
