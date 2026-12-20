package com.odininputmirror.data

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class RootMirrorProcessRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val now = 1_000_000L
    private lateinit var files: InputMirrorFiles
    private lateinit var settings: FakeSettingsRepository
    private lateinit var shell: RecordingShell
    private lateinit var procRoot: File
    private lateinit var repository: RootMirrorProcessRepository

    @Before
    fun setUp() {
        files = InputMirrorFiles(temp.newFolder("files")) { ByteArrayInputStream(FAKE_BINARY) }
        settings = FakeSettingsRepository()
        shell = RecordingShell()
        procRoot = temp.newFolder("proc")
        repository =
            RootMirrorProcessRepository(
                mirrorSettingsRepository = settings,
                files = files,
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                procRoot = procRoot,
            )
    }

    @Test
    fun isRunningBinaryCurrentFalseWhenCurrencyCheckThrows() {
        val dir = temp.newFolder("binary-check")
        val installedFiles = InputMirrorFiles(dir) { ByteArrayInputStream(FAKE_BINARY) }
        installedFiles.ensureBinaryInstalled()
        val broken =
            RootMirrorProcessRepository(
                mirrorSettingsRepository = settings,
                files = InputMirrorFiles(dir) { error("asset unavailable") },
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                procRoot = procRoot,
            )
        assertFalse(broken.isRunningBinaryCurrent())
    }

    // -- isRunning: heartbeat ---------------------------------------------------

    @Test
    fun isRunningTrueWhenHeartbeatIsFresh() {
        writeHeartbeat(ageMs = 1_000L)

        assertTrue(repository.isRunning())
    }

    @Test
    fun isRunningFalseWhenHeartbeatIsStaleAndNoGraceApplies() {
        writeHeartbeat(ageMs = HEARTBEAT_STALE_MS + 1_000L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun emptyHeartbeatFileIsNotFreshEvenWithRecentMtime() {
        // The daemon writes content on every beat; an empty file means it never actually beat
        // (e.g. a failed launch) and must not count as alive just because its mtime is recent.
        files.heartbeatFile.writeText("")
        files.heartbeatFile.setLastModified(now)

        assertFalse(repository.isRunning())
    }

    // -- isRunning: starting grace ----------------------------------------------

    @Test
    fun graceReportsRunningRightAfterStartBeforeAnyHeartbeat() {
        settings.state = MirrorSettings(expectedRunning = true, startedAt = now - 500L)

        assertTrue(repository.isRunning())
    }

    @Test
    fun graceExpiresAfterItsWindow() {
        settings.state = MirrorSettings(expectedRunning = true, startedAt = now - STARTING_GRACE_MS - 1L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun graceDoesNotApplyWhenTheStartStampIsAheadOfTheClock() {
        settings.state = MirrorSettings(expectedRunning = true, startedAt = now + 5_000L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun zombieProcessDuringGraceClearsPidFileAndExpectedRunning() {
        settings.state = MirrorSettings(expectedRunning = true, startedAt = now - 500L)
        files.pidFile.writeText("123\n")
        writeProcStat(pid = 123, state = "Z")

        assertFalse(repository.isRunning())
        assertFalse(files.pidFile.exists())
        assertFalse(settings.state.expectedRunning)
    }

    @Test
    fun liveProcessDuringGraceReportsRunning() {
        settings.state = MirrorSettings(expectedRunning = true, startedAt = now - 500L)
        files.pidFile.writeText("123\n")
        writeProcStat(pid = 123, state = "S")

        assertTrue(repository.isRunning())
    }

    // -- start / stop -------------------------------------------------------------

    @Test
    fun startSendsDaemonOutputToItsLogAndMarksTheLaunch() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
                hideNodes = listOf("/dev/input/event11"),
            ),
        )

        val command = shell.launchedDaemons.single()
        // Inside a brace group, so the launcher's trailing `>/dev/null 2>&1` cannot override it.
        val log = files.daemonLogFile.absolutePath
        assertTrue(command.endsWith(">>'$log' 2>&1; }"))
        assertTrue(command.contains("{ nice -n -20 "))
        val header = files.daemonLogFile.readText()
        assertTrue(header.contains("start /dev/input/event9 -> /dev/input/event2 hide=/dev/input/event11"))
    }

    @Test
    fun daemonLogRotatesOnceItGrowsPastItsCap() {
        files.daemonLogFile.writeText("x".repeat(70 * 1024))

        files.prepareDaemonLog("=== next ===")

        assertTrue(files.previousDaemonLogFile.length() >= 70 * 1024L)
        assertEquals("=== next ===\n", files.daemonLogFile.readText())
    }

    @Test
    fun startPassesExtraPadArguments() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
                extraPads =
                    listOf(
                        com.odininputmirror.domain.model.ExtraPadSlot(
                            slot = 2,
                            source = "/dev/input/event10",
                            hideNodes = listOf("/dev/input/event11"),
                        ),
                    ),
            ),
        )

        val command = shell.launchedDaemons.single()
        assertTrue(command.contains(" '--extra-source' '/dev/input/event10' '--slot' '2'"))
        assertTrue(command.contains(" '--extra-hide-node' '/dev/input/event11'"))
    }

    @Test
    fun startExtractsBinaryAndLaunchesGuardedQuotedCommand() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = true,
                comboHoldKillApp = true,
                virtualMouse = true,
            ),
        )

        val binary = File(File(files.pidFile.parentFile, "bin"), "input_mirror")
        assertTrue(binary.exists())

        // Kill-then-CLEAR/BUSY guard (no same-argv KEEP): relaunch is always required after CLEAR.
        assertTrue(shell.executed.any { it.contains("pidof input_mirror") && it.contains("kill") })
        val guard = shell.reads.single()
        assertTrue(guard.contains("echo BUSY") || guard.contains("BUSY"))
        assertTrue(guard.contains("echo CLEAR") || guard.contains("CLEAR"))

        val command = shell.launchedDaemons.single()
        assertTrue(command.contains("'/dev/input/event9' '/dev/input/event2'"))
        assertTrue(command.contains(" '--home-as-back'"))
        assertTrue(command.contains(" '--combo-hold-kill-app'"))
        assertTrue(command.contains(" '--virtual-mouse'"))
        assertTrue(command.contains("'--pid-file' '${files.pidFile.absolutePath}'"))
        assertTrue(command.contains("'--heartbeat-file' '${files.heartbeatFile.absolutePath}'"))
        assertTrue(command.contains("'--hidden-state-file' '${files.hiddenStateFile.absolutePath}'"))
        assertTrue(command.contains("'--config-file' '${files.configFile.absolutePath}'"))
        assertTrue(command.contains("'--control-fifo' '${files.controlFifo.absolutePath}'"))
    }

    @Test
    fun startWritesTheConfigTheDaemonWillRead() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = true,
                comboHoldKillApp = false,
                virtualMouse = true,
                configGeneration = 3L,
            ),
        )

        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 3"))
        assertTrue(config.contains("\"home_as_back\": true"))
        assertTrue(config.contains("\"combo_hold_kill_app\": false"))
        assertTrue(config.contains("\"virtual_mouse\": true"))
    }

    /**
     * The flags in a request come from the snapshot the supervisor decided on. A toggle saved while
     * the launch was in flight has already advanced the stored generation; writing THAT number next
     * to the old flags had the daemon acknowledge a change it never received, so it was never pushed.
     */
    @Test
    fun startWritesTheRequestsGenerationNotTheLatestStoredOne() {
        settings.state = settings.state.copy(configGeneration = 8L)

        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
                configGeneration = 7L,
            ),
        )

        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 7"))
        assertFalse(config.contains("\"generation\": 8"))
    }

    /**
     * Start always kills any prior daemon and relaunches (no same-argv KEEP). Pid/heartbeat are
     * cleared only after the guard proves CLEAR, then a new launch runs.
     */
    @Test
    fun startClearsPidHeartbeatAndRelaunchesWhenGuardSaysClear() {
        files.heartbeatFile.writeText("$now\n")
        files.pidFile.writeText("123\n")

        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
            ),
        )

        val guard = shell.reads.single()
        assertTrue("clear/busy guard missing: $guard", guard.contains("echo CLEAR") || guard.contains("echo BUSY"))
        assertTrue(shell.executed.any { it.contains("pidof input_mirror") && it.contains("kill") })
        val clear =
            shell.executed.single {
                it.startsWith("rm -f ") && it.contains(files.pidFile.absolutePath)
            }
        assertTrue(clear.contains(files.heartbeatFile.absolutePath))
        assertTrue(shell.launchedDaemons.single().contains("nice -n -20"))
    }

    @Test
    fun startDoesNotTreatKeepAsASuccessfulGuard() {
        shell.readResult = { "KEEP" }
        files.heartbeatFile.writeText("beat\n")

        assertThrows(IllegalStateException::class.java) {
            repository.start(
                MirrorStartRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    homeAsBack = false,
                    comboHoldKillApp = false,
                ),
            )
        }

        assertTrue(shell.launchedDaemons.isEmpty())
        assertFalse(shell.executed.any { it.startsWith("rm -f") })
        assertEquals("beat\n", files.heartbeatFile.readText())
    }

    @Test
    fun startDoesNotLaunchWhenTheGuardCannotProveTheOldDaemonExited() {
        shell.readResult = { "" }
        files.heartbeatFile.writeText("beat\n")

        assertThrows(IllegalStateException::class.java) {
            repository.start(
                MirrorStartRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    homeAsBack = false,
                    comboHoldKillApp = false,
                ),
            )
        }

        assertTrue(shell.launchedDaemons.isEmpty())
        assertFalse(shell.executed.any { it.startsWith("rm -f") })
        assertEquals("beat\n", files.heartbeatFile.readText())
    }

    @Test
    fun startDoesNotLaunchWhenADaemonSurvivesKill() {
        shell.readResult = { "BUSY" }
        files.heartbeatFile.writeText("beat\n")

        assertThrows(IllegalStateException::class.java) {
            repository.start(
                MirrorStartRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    homeAsBack = false,
                    comboHoldKillApp = false,
                ),
            )
        }

        assertTrue(shell.launchedDaemons.isEmpty())
        assertFalse(shell.executed.any { it.startsWith("rm -f") })
        assertTrue(files.heartbeatFile.exists())
    }

    @Test
    fun startRejectsKeepReplyTheSameAsBusy() {
        files.heartbeatFile.writeText("$now\n")
        files.pidFile.writeText("123\n")
        shell.readResult = { "KEEP\n" }

        assertThrows(IllegalStateException::class.java) {
            repository.start(
                MirrorStartRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    homeAsBack = false,
                    comboHoldKillApp = false,
                ),
            )
        }

        assertTrue(files.heartbeatFile.exists())
        assertTrue(files.pidFile.exists())
        assertTrue(shell.launchedDaemons.isEmpty())
        assertTrue(shell.executed.none { it.startsWith("rm -f ") })
    }

    @Test
    fun applyLiveSettingsRewritesTheConfigAndAsksForAReload() {
        var poked: File? = null
        val reloading =
            RootMirrorProcessRepository(
                mirrorSettingsRepository = settings,
                files = files,
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                procRoot = procRoot,
                sendCommand = { fifo, _ ->
                    poked = fifo
                    true
                },
            )

        val delivered =
            reloading.applyLiveSettings(
                MirrorSettings(configGeneration = 9L, homeAsBack = true, virtualMouse = false),
                ControllerMapping(listOf(Binding(ControlRef.button(304), ControlRef.button(307)))),
            )

        assertTrue(delivered)
        assertEquals(files.controlFifo, poked)
        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 9"))
        assertTrue(config.contains("\"home_as_back\": true"))
        assertTrue(config.contains("\"virtual_mouse\": false"))
        assertTrue(config.contains("\"bindings\": [[0, 304, 0, 0, 307, 0]]"))
        // The reload must never travel through PServer: that queue is serialized process-wide, and
        // keeping a toggle off it is the whole reason the fifo exists.
        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun appliedConfigGenerationReadsTheDaemonsAcknowledgement() {
        files.heartbeatFile.writeText("$now\ngeneration 12\n")
        files.heartbeatFile.setLastModified(now)

        assertEquals(12L, repository.appliedConfigGeneration())
    }

    @Test
    fun appliedConfigGenerationIsNullWhenTheDaemonNeverReportedOne() {
        // A daemon predating the ack: alive and beating, but with nothing to say about its config.
        files.heartbeatFile.writeText("$now\n")
        files.heartbeatFile.setLastModified(now)

        assertNull(repository.appliedConfigGeneration())
    }

    @Test
    fun aDaemonFromBeforeTheHandshakeIsIncompatible() {
        files.heartbeatFile.writeText("$now\ngeneration 12\n")
        files.heartbeatFile.setLastModified(now)

        assertEquals(DaemonHandshake(compatible = false, supportsRumble = false), repository.daemonHandshake())
    }

    @Test
    fun theHandshakeReportsProtocolAndCapabilities() {
        files.heartbeatFile.writeText("$now\nformat 1\nprotocol 2\ngeneration 3\ncapabilities capture monitor rumble\n")
        files.heartbeatFile.setLastModified(now)

        assertEquals(DaemonHandshake(compatible = true, supportsRumble = true), repository.daemonHandshake())
    }

    @Test
    fun noFreshHeartbeatMeansNoHandshakeYet() {
        assertNull(repository.daemonHandshake())
    }

    @Test
    fun rumbleIsNotSentToADaemonThatDidNotAdvertiseIt() {
        var sent: String? = null
        val rumbling =
            RootMirrorProcessRepository(
                mirrorSettingsRepository = settings,
                files = files,
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                procRoot = procRoot,
                sendCommand = { _, line ->
                    sent = line
                    true
                },
            )
        files.heartbeatFile.writeText("$now\nformat 1\nprotocol 2\ngeneration 3\ncapabilities capture monitor\n")
        files.heartbeatFile.setLastModified(now)

        assertFalse(rumbling.sendRumble(1, 100, 0, 250))
        assertNull(sent)

        files.heartbeatFile.writeText("$now\nformat 1\nprotocol 2\ngeneration 3\ncapabilities rumble\n")
        files.heartbeatFile.setLastModified(now)

        assertTrue(rumbling.sendRumble(1, 100, 0, 250))
        assertEquals("rumble 1 100 0 250\n", sent)
    }

    @Test
    fun healIsNoOpWhenNoHiddenStateFile() {
        repository.healOrphanedHideNodes()

        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun healIsNoOpWhenHiddenStateFileEmpty() {
        files.hiddenStateFile.writeText("")

        repository.healOrphanedHideNodes()

        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun healRunsDaemonHealModeWhenHiddenStateFilePresent() {
        files.hiddenStateFile.writeText("/dev/input/event10 13 74\n")

        repository.healOrphanedHideNodes()

        val command = shell.executed.single()
        assertTrue(command.startsWith(ownDaemonPids(files.installedBinary) + "; [ -n \"\$pids\" ] && exit 0; "))
        assertTrue(command.contains(" '--heal' "))
        assertTrue(command.contains("'--hidden-state-file' '${files.hiddenStateFile.absolutePath}'"))
    }

    @Test
    fun healBacksOffWhileTheHiddenStateFileRemains() {
        files.hiddenStateFile.writeText("/dev/input/event10 13 74\n")

        repository.healOrphanedHideNodes()
        repository.healOrphanedHideNodes()

        assertEquals(1, shell.executed.size)
        assertTrue(shell.executed.single().contains("[ -n \"\$pids\" ] && exit 0; "))
    }

    @Test
    fun healNowIgnoresTheBackoffAndReportsWhetherNodesAreBack() {
        files.hiddenStateFile.writeText("/dev/input/event10 13 74\n")

        repository.healOrphanedHideNodes()
        assertFalse(repository.healNow())
        assertEquals(2, shell.executed.size)

        files.hiddenStateFile.writeText("")
        assertTrue(repository.healNow())
    }

    @Test
    fun startPassesHideNodeArgForEachHiddenNode() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
                hideNodes = listOf("/dev/input/event10", "/dev/input/event11"),
            ),
        )

        val command = shell.launchedDaemons.single()
        assertTrue(command.contains("'--hide-node' '/dev/input/event10'"))
        assertTrue(command.contains("'--hide-node' '/dev/input/event11'"))
    }

    @Test
    fun startOmitsHideNodeArgWhenNoNodesToHide() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
            ),
        )

        assertFalse(shell.launchedDaemons.single().contains("--hide-node"))
        assertFalse(shell.launchedDaemons.single().contains("--nintendo-layout"))
    }

    @Test
    fun startPassesNintendoLayoutWhenTheTargetIsInThatMode() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                comboHoldKillApp = false,
                nintendoLayout = true,
            ),
        )

        assertTrue(shell.launchedDaemons.single().contains(" '--nintendo-layout'"))
    }

    @Test
    fun startThrowsWhenLaunchCommandIsNotDelivered() {
        shell.deliver = false

        assertThrows(IllegalStateException::class.java) {
            repository.start(
                MirrorStartRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    homeAsBack = false,
                    comboHoldKillApp = false,
                ),
            )
        }
    }

    @Test
    fun stopDeliversStopCommand() {
        repository.stop()

        assertEquals(listOf(stopMirrorCommand(files.installedBinary)), shell.executed)
    }

    @Test
    fun daemonMatchingIsByThisAppsExecutable() {
        val pids = ownDaemonPids(files.installedBinary)
        val path = files.installedBinary.absolutePath

        assertTrue(pids.contains("readlink /proc/\$p/exe"))
        assertTrue(pids.contains("'$path'|'$path (deleted)')"))
        assertTrue(stopMirrorCommand(files.installedBinary).startsWith(pids))
    }

    @Test
    fun stopThrowsWhenStopCommandIsNotDelivered() {
        shell.deliver = false

        assertThrows(IllegalStateException::class.java) { repository.stop() }
    }

    // -- helpers -------------------------------------------------------------------

    private fun writeHeartbeat(ageMs: Long) {
        files.heartbeatFile.writeText("$now\n")
        files.heartbeatFile.setLastModified(now - ageMs)
    }

    private fun writeProcStat(
        pid: Int,
        state: String,
    ) {
        val procDir = File(procRoot, pid.toString())
        procDir.mkdirs()
        File(procDir, "stat").writeText("$pid (input_mirror) $state 1 $pid $pid 0 -1\n")
    }

    @Test
    fun captureLogReadsMonitorLines() {
        assertEquals(CaptureResult.Forwarded(1, 305, 1), parseCaptureLine("out 1 305 1"))
        assertEquals(CaptureResult.Forwarded(3, 0, -42), parseCaptureLine("out 3 0 -42"))
        assertEquals(null, parseCaptureLine("out 3 x 1"))
        assertEquals(CaptureResult.Button(304), parseCaptureLine("button 304"))
        assertEquals(CaptureResult.AxisButton(304, -1), parseCaptureLine("axis_button 304 -1"))
        assertEquals(CaptureResult.Stick(0, 1, 1, -1), parseCaptureLine("stick 0 1 1 -1"))
        assertEquals(null, parseCaptureLine("button"))
        assertEquals(null, parseCaptureLine("stick 0 1"))
    }

    private companion object {
        val FAKE_BINARY = "fake-binary".toByteArray()
    }
}

private class FakeSettingsRepository(
    var state: MirrorSettings = MirrorSettings(),
) : MirrorSettingsRepository {
    override fun getSettings(): MirrorSettings = state

    override fun bumpConfigGeneration() {
        state = state.copy(configGeneration = state.configGeneration + 1)
    }

    override fun saveStarted(
        request: MirrorStartRequest,
        startedAt: Long,
    ) {
        state =
            state.copy(
                source = request.source,
                target = request.target,
                sourceGuid = request.sourceGuid,
                targetGuid = request.targetGuid,
                expectedRunning = true,
                startedAt = startedAt,
            )
    }

    override fun setExpectedRunning(expectedRunning: Boolean) {
        state = state.copy(expectedRunning = expectedRunning)
    }

    override fun setHomeAsBackEnabled(enabled: Boolean) {
        state = state.copy(homeAsBack = enabled)
    }

    override fun setComboHoldKillAppEnabled(enabled: Boolean) {
        state = state.copy(comboHoldKillApp = enabled)
    }

    override fun setVirtualMouseEnabled(enabled: Boolean) {
        state = state.copy(virtualMouse = enabled)
    }

    override fun setAutoMirrorEnabled(enabled: Boolean) {
        state = state.copy(autoMirrorEnabled = enabled)
    }

    override fun setManualInternalController(guid: String?) {
        state = state.copy(manualInternalGuid = guid)
    }

    override fun setManualExternalController(
        guid: String?,
        name: String?,
        id: String?,
    ) {
        state = state.copy(manualExternalGuid = guid, manualExternalName = name, manualExternalId = id)
    }

    override fun setControllerSlotIds(
        ids: List<String>,
        names: List<String>?,
    ) {
        val slots =
            com.odininputmirror.domain.model.ControllerSlots
                .normalize(ids)
        val slotNames =
            if (names != null) {
                com.odininputmirror.domain.model.ControllerSlots.normalize(names).mapIndexed { index, label ->
                    if (slots[index].isBlank()) "" else label
                }
            } else {
                com.odininputmirror.domain.model.ControllerSlots.alignNames(
                    state.controllerSlotIds,
                    state.controllerSlotNames,
                    slots,
                )
            }
        val playerOne =
            com.odininputmirror.domain.model.ControllerSlots
                .playerOneId(slots)
        state =
            state.copy(
                controllerSlotIds = slots,
                controllerSlotNames = slotNames,
                favoriteExternalId = playerOne,
                favoriteExternalName = slotNames.getOrNull(0)?.takeIf { playerOne != null && it.isNotBlank() },
                padPriorityIds =
                    com.odininputmirror.domain.model.ControllerSlots
                        .extraIds(slots)
                        .filter { it.isNotBlank() },
                manualExternalGuid =
                    if (com.odininputmirror.domain.model.ControllerSlots
                            .isConfigured(slots)
                    ) {
                        null
                    } else {
                        state.manualExternalGuid
                    },
                manualExternalName =
                    if (com.odininputmirror.domain.model.ControllerSlots
                            .isConfigured(slots)
                    ) {
                        null
                    } else {
                        state.manualExternalName
                    },
                manualExternalId =
                    if (com.odininputmirror.domain.model.ControllerSlots
                            .isConfigured(slots)
                    ) {
                        null
                    } else {
                        state.manualExternalId
                    },
            )
    }

    override fun setMasterEnabled(enabled: Boolean) {
        state = state.copy(masterEnabled = enabled)
    }

    override fun setManualModeOverride(mode: com.odininputmirror.domain.model.PadMode?) {
        state = state.copy(manualModeOverride = mode)
    }

    override fun setConnectDebounceMs(ms: Long) {
        state = state.copy(connectDebounceMs = ms)
    }

    override fun setDisconnectDebounceMs(ms: Long) {
        state = state.copy(disconnectDebounceMs = ms)
    }

    override fun setRumbleEnabled(enabled: Boolean) {
        state = state.copy(rumbleEnabled = enabled)
    }

    override fun setRumbleStrength(strength: Int) {
        state = state.copy(rumbleStrength = strength)
    }

    override fun setHookPackageNames(packages: List<String>) {
        state = state.copy(hookPackageNames = packages)
    }

    override fun setSystemExtrasEnabled(enabled: Boolean) {
        state = state.copy(systemExtrasEnabled = enabled)
    }

    override fun setEnabledSystemExtraIds(ids: List<String>) {
        state = state.copy(enabledSystemExtraIds = ids)
    }

    override fun setSetupCompleted(completed: Boolean) {
        state = state.copy(setupCompleted = completed)
    }

    override fun resetToDefaults() {
        state = MirrorSettings()
    }
}

private class RecordingShell : MirrorShell {
    var deliver = true
    var readResult: (String) -> String = { "CLEAR" }
    val executed = mutableListOf<String>()
    val reads = mutableListOf<String>()
    val launchedDaemons = mutableListOf<String>()

    override val isAvailable: Boolean = true

    override fun exec(command: String): Boolean {
        executed += command
        return deliver
    }

    override fun read(command: String): String {
        reads += command
        return readResult(command)
    }

    override fun launchDaemon(command: String): Boolean {
        launchedDaemons += command
        return deliver
    }
}
