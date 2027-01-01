package com.odininputmirror.data

import com.odininputmirror.data.AndroidInputDeviceRepository.ProcInputEntry
import com.odininputmirror.domain.model.FrameworkDevice

/**
 * One read of the kernel's device list, made once something asks for it, and Android's list worked out
 * from it with no read of its own. Threads asking together share both.
 */
internal class DeviceLists(
    readKernel: () -> List<ProcInputEntry>,
    toAndroid: (List<ProcInputEntry>) -> List<FrameworkDevice>,
) {
    private val kernelRead = lazy(readKernel)
    private val androidRead = lazy { toAndroid(kernel) }

    /** The text [kernel] was parsed from, for the problem report. Empty until it is read. */
    @Volatile
    var kernelText = ""

    val kernel: List<ProcInputEntry> by kernelRead
    val android: List<FrameworkDevice> by androidRead

    /** What was read misses the built-in pad, which is always there: not a reading to go by again. */
    @Volatile
    var incomplete = false

    /** False once a read has come back empty, as a failed one does, or [incomplete]. */
    val mayBeKept: Boolean
        get() =
            !incomplete &&
                !(kernelRead.isInitialized() && kernel.isEmpty()) &&
                !(androidRead.isInitialized() && android.isEmpty())

    /** Whether the kernel's list has been read and was [entries]. */
    fun saw(entries: List<ProcInputEntry>) = kernelRead.isInitialized() && kernel == entries
}

/**
 * The last [DeviceLists], for as long as nothing has changed since. Reading the kernel's list is a
 * slow root command that ran on every supervisor tick, all through a game, to find the same controllers.
 *
 * [stateNow] is what can be asked for free, and tells of every change a player can make: Android's
 * device ids are never reused, so a controller that leaves, joins or comes back changes them, and one
 * the daemon has hidden from Android stops the daemon, or takes its Dock Pad away, when it leaves.
 * In case something is still missed, the kernel's list is compared every [CONFIRM_MS].
 */
internal class KeptDeviceLists(
    private val readKernel: () -> List<ProcInputEntry>,
    private val toAndroid: (List<ProcInputEntry>) -> List<FrameworkDevice>,
    private val stateNow: () -> Any,
    private val nowMs: () -> Long,
) {
    private var kept: DeviceLists? = null
    private var keptState: Any? = null
    private var confirmedAtMs = 0L

    /** The kept lists, or new ones to be read. */
    @Synchronized
    fun current(): DeviceLists {
        val state = stateNow()
        val known = kept?.takeIf { it.mayBeKept && keptState == state }
        if (known != null && nowMs() - confirmedAtMs < CONFIRM_MS) return known
        val kernel = if (known != null) readKernel() else null
        confirmedAtMs = nowMs()
        if (known != null && kernel != null && known.saw(kernel)) return known
        keptState = state
        return DeviceLists(
            readKernel = { kernel?.ifEmpty { null } ?: readKernel() },
            toAndroid = toAndroid,
        ).also { kept = it }
    }

    @Synchronized
    fun drop() {
        kept = null
    }

    companion object {
        const val CONFIRM_MS = 30_000L
    }
}
