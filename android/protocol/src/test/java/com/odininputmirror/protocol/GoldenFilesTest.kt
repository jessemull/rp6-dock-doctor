package com.odininputmirror.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same files `daemon_test.c` reads: what the app writes is what the daemon parses. */
class GoldenFilesTest {
    private val files = "/data/user/0/com.jessemull.rp6dockdoctor/files"

    private fun golden(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/golden/$name")) { "missing golden/$name" }
            .bufferedReader()
            .use { it.readText() }

    private fun goldenLines(name: String): List<String> = golden(name).lines().filter { it.isNotEmpty() }

    @Test
    fun launchArgsMatchTheGolden() {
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
                homeAsBack = true,
                comboHoldKillApp = true,
                virtualMouse = true,
                nintendoLayout = true,
                hideNodes = listOf("/dev/input/event11"),
                extraSources = listOf(ExtraSource("/dev/input/event12", 2, listOf("/dev/input/event13"))),
            )
        assertEquals(goldenLines("launch-args.txt"), launch.argv())
    }

    @Test
    fun padsOnlyArgsMatchTheGolden() {
        val launch =
            DaemonPadsOnly(
                target = "/dev/input/event2",
                hiddenStateFile = "$files/input_mirror.hidden",
                configFile = "$files/input_mirror.config.json",
                captureFile = "$files/input_mirror.capture",
                controlFifo = "$files/input_mirror.ctl",
                pidFile = "$files/input_mirror.pid",
                heartbeatFile = "$files/input_mirror.heartbeat",
                extraSources = listOf(ExtraSource("/dev/input/event12", 2, listOf("/dev/input/event13"))),
            )
        assertEquals(goldenLines("pads-only-args.txt"), launch.argv())
    }

    @Test
    fun healArgsMatchTheGolden() {
        assertEquals(goldenLines("heal-args.txt"), DaemonHeal("$files/input_mirror.hidden").argv())
    }

    @Test
    fun keeperArgsMatchTheGolden() {
        val keeper =
            DaemonKeeper(
                restoreFile = "$files/input_mirror.restore",
                pidFile = "$files/rp6dd_keeper.pid",
                heartbeatFile = "$files/rp6dd_keeper.heartbeat",
            )
        assertEquals(goldenLines("keeper-args.txt"), keeper.argv())
    }

    @Test
    fun restorePlanMatchesTheGolden() {
        val plan =
            RestorePlan(
                listOf(
                    RestoreEntry.Setprop("persist.vendor.fan.mode", "2"),
                    RestoreEntry.SettingsPut("system", "screen_brightness_mode", "1"),
                    RestoreEntry.SettingsDelete("global", "stay_on_while_plugged_in"),
                ),
            )
        assertEquals(golden("restore-plan.txt"), plan.encode())
    }

    @Test
    fun aRestorePlanLeavesOutWhatTheDaemonWouldRefuse() {
        val plan =
            RestorePlan(
                listOf(
                    RestoreEntry.Setprop("ok.key", "1"),
                    RestoreEntry.Setprop("bad;key", "1"),
                    RestoreEntry.Setprop("-flag", "1"),
                    RestoreEntry.SettingsPut("vendor", "k", "1"),
                    RestoreEntry.SettingsPut("system", "k", "line\nbreak"),
                    RestoreEntry.SettingsPut("system", "k", "tab\there"),
                ),
            )
        assertEquals("rp6dd-restore 1\nsetprop\tok.key\t1\n", plan.encode())
        assertEquals("rp6dd-restore 1\n", RestorePlan(emptyList()).encode())
    }

    @Test
    fun everyFlagIsInTheUsageTextAndNothingElse() {
        val inUsage = Regex("--[a-z-]+").findAll(golden("usage.txt")).map { it.value }.toSet()
        assertEquals(DaemonFlag.ALL, inUsage)
    }

    @Test
    fun controlCommandsMatchTheGolden() {
        val commands =
            listOf(
                ControlCommand.Reload,
                ControlCommand.CaptureButton,
                ControlCommand.CaptureStick,
                ControlCommand.CaptureOff,
                ControlCommand.MonitorOn,
                ControlCommand.MonitorOff,
                ControlCommand.Rumble(slot = 1, strong = 65535, weak = 0, durationMs = 250),
                ControlCommand.AddExtra(ExtraSource("/dev/input/event14", 3, listOf("/dev/input/event15"))),
                ControlCommand.SlotCapture(slot = 2, want = "button"),
                ControlCommand.SlotMonitor(slot = 3, on = true),
                ControlCommand.CapturePress,
            )
        assertEquals(goldenLines("control-commands.txt"), commands.map { it.wire })
        commands.forEach { assertEquals("${it.wire}\n", it.line) }
    }

    @Test
    fun configMatchesTheGolden() {
        val config =
            DaemonConfig(
                generation = 7,
                homeAsBack = true,
                comboHoldKillApp = false,
                virtualMouse = true,
                bindings = listOf(BindingRow(0, 304, 0, 0, 305, 0), BindingRow(1, 0, 1, 1, 3, -1)),
                extraBindings =
                    mapOf(
                        2 to listOf(BindingRow(1, 3, 1, 1, 2, 1)),
                        4 to listOf(BindingRow(0, 307, 0, 0, 308, 0)),
                    ),
            )
        assertEquals(golden("config.json"), config.encode())
    }

    @Test
    fun heartbeatMatchesTheGolden() {
        val text = golden("heartbeat.txt")
        val heartbeat =
            Heartbeat(
                generation = 7,
                protocol = PROTOCOL_VERSION,
                format = HEARTBEAT_FORMAT,
                capabilities =
                    setOf(
                        Capability.CAPTURE,
                        Capability.MONITOR,
                        Capability.RAW_MONITOR,
                        Capability.PADS_ONLY,
                        Capability.ADD_EXTRA,
                        Capability.SLOT_CAPTURE,
                        Capability.SLOT_MAPPING,
                    ),
            )
        assertEquals(heartbeat, Heartbeat.decode(text))
        assertEquals(text, heartbeat.encode(timestampMs = 123456))
        assertTrue(heartbeat.speaksOurProtocol)
    }

    @Test
    fun aHeartbeatFromBeforeTheHandshakeIsAMismatch() {
        val heartbeat = Heartbeat.decode(golden("heartbeat-v1.txt"))
        assertEquals(7L, heartbeat.generation)
        assertNull(heartbeat.protocol)
        assertFalse(heartbeat.speaksOurProtocol)
    }

    @Test
    fun anotherProtocolOrFormatIsAMismatch() {
        assertFalse(Heartbeat.decode("1\nformat 1\nprotocol ${PROTOCOL_VERSION + 1}\n").speaksOurProtocol)
        assertFalse(Heartbeat.decode("1\nformat 1\nprotocol 2\n").speaksOurProtocol)
        assertFalse(Heartbeat.decode("1\nformat 2\nprotocol $PROTOCOL_VERSION\n").speaksOurProtocol)
    }

    @Test
    fun anEmptyCapabilityListDecodesToNothing() {
        assertEquals(emptySet<String>(), Heartbeat.decode("1\nprotocol 2\ncapabilities\n").capabilities)
    }

    @Test
    fun hiddenStateMatchesTheGolden() {
        val text = golden("hidden-state.txt")
        val state = HiddenState.decode(text)
        val mode = "660".toInt(8)
        assertEquals(
            listOf(
                HiddenNode("/dev/input/event9", 13, 73, 0x2022, mode, 0, 1004, "u:object_r:input_device:s0"),
                HiddenNode("/dev/input/event11", 13, 75, 0x2022, mode, 0, 1004, null),
            ),
            state.nodes,
        )
        assertEquals(0, state.unreadableLines)
        assertEquals(text, state.encode())
    }

    @Test
    fun heartbeatWithoutAGenerationDecodesToNull() {
        assertNull(Heartbeat.decode("123\n").generation)
    }

    @Test
    fun hiddenStateFromAnOlderDaemonStillDecodes() {
        val state = HiddenState.decode("/dev/input/event10 13 74\ngarbage\n")
        assertEquals(listOf(HiddenNode("/dev/input/event10", 13, 74)), state.nodes)
        assertEquals(1, state.unreadableLines)
        assertTrue(state.isSupported)
        assertTrue(state.encode().startsWith("# input_mirror hidden-state 1\n"))
    }

    @Test
    fun hiddenStateOfAnotherVersionIsNotRead() {
        val state = HiddenState.decode("# input_mirror hidden-state 2\n/dev/input/event10 13 74\n")
        assertEquals(2, state.version)
        assertFalse(state.isSupported)
        assertTrue(state.nodes.isEmpty())
        assertEquals(0, state.unreadableLines)
    }
}
