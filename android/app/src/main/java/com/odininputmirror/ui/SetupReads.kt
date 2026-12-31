package com.odininputmirror.ui

import com.odininputmirror.data.PadReading
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Layout

/**
 * The open setup's controller, read once and shared by its drawing, Test, Press to Map and navigation.
 * [forget] it whenever the answer may change: another controller, a reconnect, or a saved profile.
 */
internal class SetupReads(
    /** What the node at a path declares now. */
    private val layoutOf: (String) -> Layout?,
    private val read: (MappingKey, String, Int) -> PadReading,
) {
    private data class Asked(
        val key: MappingKey,
        val sourcePath: String,
        val player: Int,
    )

    @Volatile
    private var kept: Pair<Asked, PadReading>? = null

    // Counts [forget]s, so a read begun before one is not kept after it.
    @Volatile
    private var forgotten = 0

    /** The reading if it is already here, without blocking. */
    fun ready(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading? = kept?.takeIf { it.first == Asked(key, sourcePath, player) }?.second

    /** The reading, waiting for the one under way rather than starting a second. BLOCKS on privileged reads. */
    @Synchronized
    fun of(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading {
        ready(key, sourcePath, player)?.let { return it }
        val asOf = forgotten
        val reading = read(key, sourcePath, player)
        // One that failed is worth asking again.
        if (asOf == forgotten && reading.meaning != null && reading.layout != null) {
            kept = Asked(key, sourcePath, player) to reading
        }
        return reading
    }

    /**
     * Whether the pad at [sourcePath] is no longer the one [reading] describes. One that came back in
     * another mode keeps its ids, name and node, so only this tells. BLOCKS on a privileged read.
     */
    fun outOfDate(
        sourcePath: String,
        reading: PadReading,
    ): Boolean = runCatching { layoutOf(sourcePath) }.getOrNull().let { it != null && it != reading.layout }

    fun forget() {
        forgotten++
        kept = null
    }
}
