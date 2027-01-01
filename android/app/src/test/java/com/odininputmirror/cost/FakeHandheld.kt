package com.odininputmirror.cost

import android.app.Application
import android.hardware.input.InputManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.protocol.PROTOCOL_VERSION
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.InputDeviceBuilder
import java.io.File
import java.util.Collections

/**
 * A Retroid Pocket 6 with [pads] controllers connected, which keeps every root command it is asked
 * to run. The app above it is the real one.
 */
internal class FakeHandheld(
    private val context: Application,
    private val pads: Int,
) : MirrorShell {
    private class Node(
        val number: Int,
        val name: String,
        val vendor: Int,
        val product: Int,
        val uniq: String,
    ) {
        val path get() = "/dev/input/event$number"
    }

    private val builtIn = Node(7, "Retroid Pocket Controller", 0x2022, 0x3001, "")
    private val external =
        (1..pads).map { Node(8 + it, "Test Pad $it", 0x2dc8, 0x3010 + it, "e4:17:d8:00:00:0$it") }
    private val nodes = Collections.synchronizedList((listOf(builtIn) + external).toMutableList())
    private val inputs = shadowOf(context.getSystemService(InputManager::class.java))
    private val heartbeat = File(context.filesDir, "input_mirror.heartbeat")
    private var daemonRuns = false
    private val ran = Collections.synchronizedList(mutableListOf<String>())

    val slotIds = (0 until SLOTS).map { external.getOrNull(it)?.let { pad -> "uniq/${pad.uniq}" }.orEmpty() }

    val graph =
        InputMirrorGraph(
            context,
            forceDockMode = false,
            privilegedShell = this,
            nodeExists = ::exists,
            // Robolectric has no pipes; a plain file takes the app's commands to the daemon just as well.
            makeFifo = { File(it).createNewFile() },
        )

    init {
        nodes.forEach(::list)
        graph.settingsRepository.setControllerSlotIds(slotIds, List(SLOTS) { "" })
        graph.settingsRepository.setSetupCompleted(true)
    }

    private fun list(node: Node) {
        inputs.addInputDevice(
            InputDeviceBuilder
                .newBuilder()
                .setId(node.number)
                .setName(node.name)
                .setDescriptor("descriptor-${node.number}")
                .setVendorId(node.vendor)
                .setProductId(node.product)
                .setSources(InputDevice.SOURCE_GAMEPAD)
                .build(),
        )
        inputs.addInputDeviceKeys(node.number, intArrayOf(KeyEvent.KEYCODE_BUTTON_A))
    }

    // What the daemon was told to hide: gone from /dev and from Android, still in the kernel's list.
    private val hidden = Collections.synchronizedSet(mutableSetOf<String>())

    private fun exists(path: String) = path !in hidden && nodes.any { it.path == path }

    /** How often [action] had each root command run, the cheapest fact about it that matters. */
    fun cost(action: () -> Unit): Map<String, Int> {
        ran.clear()
        action()
        return synchronized(ran) { ran.groupingBy(::label).eachCount().toSortedMap() }
    }

    /** The running daemon's once-a-second heartbeat, which says it took the config it was last given. */
    fun beat() {
        if (!daemonRuns) return
        heartbeat.writeText(
            "${SystemClock.uptimeMillis()}\nformat 1\nprotocol $PROTOCOL_VERSION\n" +
                "generation ${graph.settingsRepository.getSettings().configGeneration}\n" +
                "capabilities capture monitor raw-monitor pads-only add-extra slot-capture slot-mapping\n",
        )
    }

    /** Another controller connects. */
    fun connect() {
        val pad = Node(JOINING_NODE, "Late Pad", 0x2dc8, 0x3019, "e4:17:d8:00:00:09")
        nodes += pad
        list(pad)
    }

    /** Controller 1 is switched off: Android never knew of it, hidden as it was, and the daemon ends. */
    fun dropControllerOne() {
        nodes.removeAll { it.path == external.first().path }
        stopDaemon()
    }

    private fun startDaemon(command: String) {
        daemonRuns = true
        hidden += HIDE_FLAG.findAll(command).map { it.groupValues[1] }
        nodes.filter { it.path in hidden }.forEach { inputs.removeInputDevice(it.number) }
        SLOT_FLAG.findAll(command).map { it.groupValues[1].toInt() }.forEach { player ->
            val dockPad = Node(DOCK_PAD_NODES + player, "Dock Pad $player", 0x2323, 1 + player, "")
            nodes += dockPad
            list(dockPad)
        }
        beat()
    }

    private fun stopDaemon() {
        daemonRuns = false
        nodes.filter { it.path in hidden }.forEach(::list)
        hidden.clear()
        heartbeat.delete()
        nodes.filter { it.number > DOCK_PAD_NODES }.forEach { inputs.removeInputDevice(it.number) }
        nodes.removeAll { it.number > DOCK_PAD_NODES }
    }

    override val isAvailable = true

    override fun exec(command: String): Boolean {
        ran += command
        if (label(command) == STOP) stopDaemon()
        return true
    }

    override fun read(command: String): String {
        ran += command
        return when {
            KERNEL_LIST in command -> nodes.joinToString("\n\n", postfix = "\n", transform = ::kernelEntry)
            ANDROID_LIST in command ->
                nodes
                    .filter {
                        exists(
                            it.path,
                        )
                    }.joinToString("", "Event Hub State:\n  Devices:\n", transform = ::hubEntry)
            "echo CLEAR" in command -> "CLEAR"
            else -> ""
        }
    }

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean {
        ran += LAUNCH
        startDaemon(command)
        return true
    }

    private fun label(command: String) =
        when {
            KERNEL_LIST in command -> KERNEL_LIST
            ANDROID_LIST in command -> ANDROID_LIST
            "echo CLEAR" in command -> PROBE
            "kill -TERM" in command -> STOP
            command.startsWith("rm -f") -> CLEAN
            // Anything new shows up by its own name and fails the budget.
            else -> command
        }

    private fun kernelEntry(node: Node) =
        """
        I: Bus=0005 Vendor=%04x Product=%04x Version=0100
        N: Name="${node.name}"
        P: Phys=
        S: Sysfs=/devices/virtual/input/input${node.number}
        U: Uniq=${node.uniq}
        H: Handlers=event${node.number}
        B: PROP=0
        B: EV=b
        B: KEY=$KEYS
        B: ABS=30627
        """.trimIndent().format(node.vendor, node.product)

    private fun hubEntry(node: Node) =
        """
        |    ${node.number}: ${node.name}
        |      Path: ${node.path}
        |      Descriptor: descriptor-${node.number}
        |      UniqueId: ${node.uniq}
        |      Identifier: bus=0x0005, vendor=0x%04x, product=0x%04x, version=0x0100
        |      KeyLayoutFile: /system/usr/keylayout/Generic.kl
        |
        """.trimMargin().format(node.vendor, node.product)

    companion object {
        const val SLOTS = 4
        const val KERNEL_LIST = "/proc/bus/input/devices"
        const val ANDROID_LIST = "dumpsys input"
        const val STOP = "stop the daemon"
        const val PROBE = "is the daemon gone"
        const val CLEAN = "clear its files"
        const val LAUNCH = "launch the daemon"

        private const val JOINING_NODE = 15
        private const val DOCK_PAD_NODES = 20
        private val SLOT_FLAG = Regex("""--slot'? '?(\d)""")
        private val HIDE_FLAG = Regex("""hide-node'? '?(/dev/input/event\d+)""")

        // The RP6's own pad, from its /proc entry.
        private const val KEYS = "10 f00000000 0 0 0 7fff000000000000 4 40000000 c004000000000 0"
    }
}
