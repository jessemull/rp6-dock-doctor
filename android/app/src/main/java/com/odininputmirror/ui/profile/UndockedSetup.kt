package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.LocalPadCapture
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.PressSource

/** The press source the setup screen reads now: the daemon while docked, the pad itself undocked. */
class SetupPressSource(
    private val daemon: PressSource,
) : PressSource {
    @Volatile
    private var current: PressSource = daemon

    fun use(source: PressSource) {
        current = source
    }

    fun useDaemon() {
        current = daemon
    }

    override fun beginCapture(
        kind: CaptureKind,
        player: Int,
    ) = current.beginCapture(kind, player)

    override fun endCapture(player: Int) = current.endCapture(player)

    override fun beginMonitor(player: Int) = current.beginMonitor(player)

    override fun endMonitor(player: Int) = current.endMonitor(player)

    override fun readCaptures(offset: Long): CaptureRead = current.readCaptures(offset)

    override fun clearCaptures() = current.clearCaptures()
}

/**
 * Setting a controller up with no daemon running: its presses read through Android instead, from
 * the node the docked daemon would read, so the profile made is the one docked play uses.
 *
 * Refused, so the screen can ask for a dock instead, when Android does not list that node or reads
 * it through its own key layout file: a scan code or axis could then not be read back to the code
 * the daemon sees.
 */
class UndockedSetup(
    private val presses: SetupPressSource,
    private val devices: InputDeviceRepository,
    /**
     * How the pad plays docked as that player, remaps included, for lighting the test view as docked
     * play would.
     */
    private val playing: (MappingKey, String, Int) -> ControllerMeaning?,
) {
    /** Start reading the pad on [node]. Blocks on a privileged read, so never on the main thread. */
    fun open(
        key: MappingKey,
        node: String,
        player: Int,
    ): Boolean = devices.inOneRead { openPad(key, node, player) }

    private fun openPad(
        key: MappingKey,
        node: String,
        player: Int,
    ): Boolean {
        val listed = devices.frameworkDevice(node) ?: return refused("$node is not listed by Android")
        if (!listed.usesGenericLayout) return refused("$node is read through ${listed.keyLayoutFile}")
        val reads = PadMatch(listed.name, listed.vendorId, listed.productId, listed.descriptor)
        val travels =
            AndroidPadInput.deviceFor(reads)?.let(AndroidPadInput::travelsOf)
                ?: return refused("no input device matches $node")
        // Only this pad's real node. Matching every same-name pad would swallow the other controller.
        val realListed =
            devices
                .identity(key)
                ?.path
                ?.takeIf { it.isNotBlank() && it != node }
                ?.let(devices::frameworkDevice)
        val real =
            realListed
                ?.let { PadMatch(it.name, it.vendorId, it.productId, it.descriptor) }
                ?.takeIf { it.descriptor != null && it.descriptor != reads.descriptor }
        val capture = LocalPadCapture(forwarded = { playing(key, node, player)?.simulator(travels) })
        AndroidPadInput.active =
            AndroidPadInput(capture, reads, listOfNotNull(real)).also { it.navigating = navigating }
        presses.use(capture)
        return true
    }

    private fun refused(why: String): Boolean {
        AppLog.i("UndockedSetup", "Undocked setup refused: $why")
        return false
    }

    @Volatile
    private var navigating = false

    /** Whether the pad moves around the screen now, as it does whenever no step or test is reading it. */
    fun navigable(on: Boolean) {
        navigating = on
        AndroidPadInput.active?.navigating = on
    }

    fun close() {
        navigating = false
        AndroidPadInput.active = null
        presses.useDaemon()
    }
}
