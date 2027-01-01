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
                selectR1Home = true,
                virtualMouse = true,
                selectL1Back = true,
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
                    RestoreEntry.DoNotDisturbOff,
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
    fun aRestorePlanKeepsToTheDaemonsCapAndNamesWhatItLeftOut() {
        val entries = (1..18).map { RestoreEntry.Setprop("key.$it", "1") }
        val plan = RestorePlan(entries)
        assertEquals(
            RestorePlan.MAX_ENTRIES + 1,
            plan
                .encode()
                .trimEnd()
                .lines()
                .size,
        )
        assertEquals(entries.takeLast(2), plan.overCap)
    }

    @Test
    fun aRestoreEntryIsValidUpToTheDaemonsLengths() {
        assertTrue(RestoreEntry.Setprop("k".repeat(96), "v".repeat(256)).isValid)
        assertFalse(RestoreEntry.Setprop("k".repeat(97), "v").isValid)
        assertFalse(RestoreEntry.Setprop("k", "v".repeat(257)).isValid)
    }

    @Test
    fun aSerialTheDaemonCannotTakeIsLeftOut() {
        val spaced = ExtraSource("/dev/input/event14", 3, vendor = 1, product = 2, uniq = "AB CD")
        assertEquals("add-extra 3 /dev/input/event14 id 0001 0002", ControlCommand.AddExtra(spaced).wire)
        assertFalse(launchWithUniq("u".repeat(128)).contains(DaemonFlag.SOURCE_UNIQ))
        assertTrue(launchWithUniq("u".repeat(127)).contains(DaemonFlag.SOURCE_UNIQ))
    }

    @Test
    fun everyFlagIsInTheUsageTextAndNothingElse() {
        val inUsage = Regex("--[a-z0-9-]+").findAll(golden("usage.txt")).map { it.value }.toSet()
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
                ControlCommand.AddExtra(ExtraSource("/dev/input/event14", 3, listOf("/dev/input/event15"))),
                ControlCommand.SlotCapture(slot = 2, want = SlotCaptureWant.BUTTON),
                ControlCommand.SlotMonitor(slot = 3, on = true),
                ControlCommand.CapturePress,
                ControlCommand.Arrange(PlayerSeats(listOf("/dev/input/event12", "/dev/input/event9", null, null))),
            )
        // The daemon also parses `rumble`, which the app never sends.
        val sent = goldenLines("control-commands.txt").filterNot { it.startsWith("rumble ") }
        assertEquals(sent, commands.map { it.wire })
        commands.forEach { assertEquals("${it.wire}\n", it.line) }
    }

    @Test
    fun configMatchesTheGolden() {
        val config =
            DaemonConfig(
                generation = 7,
                homeAsBack = true,
                selectR1Home = false,
                virtualMouse = true,
                selectL1Back = true,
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
                        "capture",
                        "monitor",
                        "raw-monitor",
                        "pads-only",
                        "add-extra",
                        "slot-capture",
                        "slot-mapping",
                        "arrange",
                    ),
                players = PlayerSeats(listOf("/dev/input/event9", "/dev/input/event12", null, null)),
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
    fun aPausedSeatingReadsBackAndAnythingElseDoesNot() {
        val paused = PlayerSeats(listOf(null, "/dev/input/event12", null, null), playerOnePaused = true)
        assertEquals("pause - /dev/input/event12 - -", paused.wire)
        assertEquals(paused, PlayerSeats.decode(paused.wire))
        assertNull(PlayerSeats.decode("forward - - -"))
        assertNull(PlayerSeats.decode("swap - - - -"))
        assertNull(Heartbeat.decode("1\nprotocol $PROTOCOL_VERSION\n").players)
    }

    @Test
    fun aPausedPlayerOneIsAskedForByFlag() {
        val launch = DaemonLaunch("s", "t", "h", "c", "f", "cap", "p", "hb", primaryPaused = true)
        assertTrue(launch.argv().contains(DaemonFlag.PRIMARY_PAUSED))
        assertFalse(launch.copy(primaryPaused = false).argv().contains(DaemonFlag.PRIMARY_PAUSED))
    }

    @Test
    fun anEmptyCapabilityListDecodesToNothing() {
        assertEquals(emptySet<String>(), Heartbeat.decode("1\nprotocol 2\ncapabilities\n").capabilities)
    }

    @Test
    fun heartbeatWithoutAGenerationDecodesToNull() {
        assertNull(Heartbeat.decode("123\n").generation)
    }

    private fun launchWithUniq(uniq: String) =
        DaemonLaunch("s", "t", "h", "c", "f", "cap", "p", "hb", sourceUniq = uniq).argv()
}
