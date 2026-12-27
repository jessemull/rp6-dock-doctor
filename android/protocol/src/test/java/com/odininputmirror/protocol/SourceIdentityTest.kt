package com.odininputmirror.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Vendor, product and uniq travel with a launch and with `add-extra`, matching the daemon parsers. */
class SourceIdentityTest {
    private val files = "/data/user/0/com.jessemull.rp6dockdoctor/files"

    @Test
    fun launchArgsCarrySourceAndExtraIdentity() {
        val launch =
            DaemonLaunch(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                hiddenStateFile = "$files/input_mirror.hidden",
                configFile = "$files/input_mirror.config.json",
                controlFifo = "$files/input_mirror.ctl",
                captureFile = "$files/input_mirror.capture",
                pidFile = "$files/input_mirror.pid",
                heartbeatFile = "$files/input_mirror.heartbeat",
                extraSources =
                    listOf(
                        ExtraSource(
                            path = "/dev/input/event12",
                            slot = 2,
                            hideNodes = listOf("/dev/input/event13"),
                            vendor = 0x045e,
                            product = 0x028e,
                            uniq = "pad-2",
                        ),
                    ),
                sourceVendor = 0x2dc8,
                sourceProduct = 0x3106,
                sourceUniq = "built-in",
            )
        assertEquals(golden("launch-args-identity.txt"), launch.argv())
    }

    @Test
    fun padsOnlyArgsCarryExtraIdentity() {
        val launch =
            DaemonPadsOnly(
                target = "/dev/input/event2",
                hiddenStateFile = "$files/input_mirror.hidden",
                configFile = "$files/input_mirror.config.json",
                captureFile = "$files/input_mirror.capture",
                controlFifo = "$files/input_mirror.ctl",
                pidFile = "$files/input_mirror.pid",
                heartbeatFile = "$files/input_mirror.heartbeat",
                extraSources =
                    listOf(
                        ExtraSource(
                            path = "/dev/input/event12",
                            slot = 2,
                            vendor = 0x045e,
                            product = 0x028e,
                            uniq = "pad-2",
                        ),
                    ),
            )
        assertEquals(
            listOf(
                "--no-primary",
                "/dev/input/event2",
                "--extra-source",
                "/dev/input/event12",
                "--slot",
                "2",
                "--extra-vendor",
                "045e",
                "--extra-product",
                "028e",
                "--extra-uniq",
                "pad-2",
                "--hidden-state-file",
                "$files/input_mirror.hidden",
                "--config-file",
                "$files/input_mirror.config.json",
                "--capture-file",
                "$files/input_mirror.capture",
                "--control-fifo",
                "$files/input_mirror.ctl",
                "--pid-file",
                "$files/input_mirror.pid",
                "--heartbeat-file",
                "$files/input_mirror.heartbeat",
            ),
            launch.argv(),
        )
    }

    @Test
    fun addExtraCarriesIdentityBeforeHideNodes() {
        val command =
            ControlCommand.AddExtra(
                ExtraSource(
                    path = "/dev/input/event14",
                    slot = 3,
                    hideNodes = listOf("/dev/input/event15"),
                    vendor = 0x045e,
                    product = 0x028e,
                    uniq = "pad-3",
                ),
            )
        assertEquals(golden("add-extra-identity.txt"), listOf(command.wire))
    }

    @Test
    fun aPartialIdentityIsLeftOffTheWire() {
        val source =
            ExtraSource(
                path = "/dev/input/event14",
                slot = 3,
                vendor = 0x045e,
                product = null,
                uniq = "  ",
            )
        val wire = ControlCommand.AddExtra(source).wire
        assertEquals("add-extra 3 /dev/input/event14", wire)
        assertFalse(wire.contains(" id "))
        assertFalse(wire.contains(" uniq "))

        val launch =
            DaemonLaunch(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                hiddenStateFile = "$files/input_mirror.hidden",
                configFile = "$files/input_mirror.config.json",
                controlFifo = "$files/input_mirror.ctl",
                captureFile = "$files/input_mirror.capture",
                pidFile = "$files/input_mirror.pid",
                heartbeatFile = "$files/input_mirror.heartbeat",
                sourceVendor = 0x2dc8,
                sourceProduct = null,
                sourceUniq = "",
            )
        assertFalse(launch.argv().contains("--source-vendor"))
        assertFalse(launch.argv().contains("--source-uniq"))
    }

    /** The lines of a golden file, which the daemon's host tests read as well. */
    private fun golden(name: String): List<String> =
        checkNotNull(javaClass.getResource("/golden/$name")) { "missing golden file $name" }
            .readText()
            .lines()
            .filter { it.isNotEmpty() }
}
