package com.odininputmirror.ui

import com.odininputmirror.data.AppLog
import com.odininputmirror.data.PadReading
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Layout
import java.util.concurrent.atomic.AtomicInteger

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

    /** [asOf] is [forgotten] when the read began: one begun before a [forget] is no longer an answer. */
    private class Kept(
        val asked: Asked,
        val reading: PadReading,
        val asOf: Int,
    )

    @Volatile
    private var kept: Kept? = null

    // Counts [forget]s.
    private val forgotten = AtomicInteger()

    /** The reading if it is already here, without blocking. */
    fun ready(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading? = kept?.takeIf { it.asked == Asked(key, sourcePath, player) && it.asOf == forgotten.get() }?.reading

    /** The reading, waiting for the one under way rather than starting a second. BLOCKS on privileged reads. */
    @Synchronized
    fun of(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading {
        ready(key, sourcePath, player)?.let { return it }
        val asOf = forgotten.get()
        val reading = read(key, sourcePath, player)
        // One that failed is worth asking again.
        if (reading.meaning != null && reading.layout != null) {
            kept = Kept(Asked(key, sourcePath, player), reading, asOf)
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
    ): Boolean =
        runCatching { layoutOf(sourcePath) }
            .onFailure { AppLog.w(TAG, "Could not check whether the controller changed", it) }
            .getOrNull()
            .let { it != null && it != reading.layout }

    /** Never waits for a read under way, so it is safe on the main thread. */
    fun forget() {
        forgotten.incrementAndGet()
        kept = null
    }

    private companion object {
        const val TAG = "SetupReads"
    }
}
