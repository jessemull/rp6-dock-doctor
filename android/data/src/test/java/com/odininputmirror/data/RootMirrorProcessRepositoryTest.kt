package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.fixtures.FakeMirrorRuntimeRepository
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.DaemonSeats
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.protocol.ControlCommand
import com.odininputmirror.protocol.ExtraSource
import com.odininputmirror.protocol.SlotCaptureWant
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
    private var mono = now
    private val sent = mutableListOf<String>()
    private var nodeUniqs = emptyMap<String, String>()
    private var uniqReads = 0
    private lateinit var files: InputMirrorFiles
    private lateinit var runtime: FakeMirrorRuntimeRepository
    private lateinit var shell: RecordingShell
    private lateinit var procRoot: File
    private lateinit var repository: RootMirrorProcessRepository

    @Before
    fun setUp() {
        files = InputMirrorFiles(temp.newFolder("files")) { ByteArrayInputStream(FAKE_BINARY) }
        runtime = FakeMirrorRuntimeRepository()
        shell = RecordingShell(readResult = { "CLEAR" })
        procRoot = temp.newFolder("proc")
        repository =
            RootMirrorProcessRepository(
                mirrorRuntimeRepository = runtime,
                files = files,
                nodeUniqs = {
                    uniqReads++
                    nodeUniqs
                },
                shell = shell,
                nowMillis = { now },
                monoNow = { mono },
                uptimeNow = { now },
                procRoot = procRoot,
                sendCommand = { _, line ->
                    sent += line
                    true
                },
            )
    }

    @Test
    fun isRunningBinaryCurrentFalseWhenCurrencyCheckThrows() {
        val dir = temp.newFolder("binary-check")
        val installedFiles = InputMirrorFiles(dir) { ByteArrayInputStream(FAKE_BINARY) }
        installedFiles.ensureBinaryInstalled()
        val broken =
            RootMirrorProcessRepository(
                mirrorRuntimeRepository = runtime,
                files = InputMirrorFiles(dir) { error("asset unavailable") },
                nodeUniqs = { nodeUniqs },
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                uptimeNow = { now },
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
    fun aWallClockChangeDoesNotHideARunningDaemon() {
        writeHeartbeat(ageMs = 1_000L)
        listOf(0L, System.currentTimeMillis() + 86_400_000L).forEach { fileTime ->
            files.heartbeatFile.setLastModified(fileTime)

            assertTrue("file time $fileTime", repository.isRunning())
        }
    }

    @Test
    fun aHeartbeatFromBeforeARebootIsNotFresh() {
        writeHeartbeat(ageMs = -60_000L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun isRunningFalseWhenHeartbeatIsStaleAndNoGraceApplies() {
        writeHeartbeat(ageMs = HEARTBEAT_STALE_MS + 1_000L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun emptyHeartbeatFileIsNotFresh() {
        // The daemon writes content on every beat; an empty file means it never actually beat
        // (e.g. a failed launch) and must not count as alive just because it was just written.
        files.heartbeatFile.writeText("")

        assertFalse(repository.isRunning())
    }

    // -- isRunning: starting grace ----------------------------------------------

    @Test
    fun graceReportsRunningRightAfterStartBeforeAnyHeartbeat() {
        runtime.state = MirrorRuntimeState(expectedRunning = true, startedAt = now - 500L)

        assertTrue(repository.isRunning())
    }

    @Test
    fun graceExpiresAfterItsWindow() {
        runtime.state = MirrorRuntimeState(expectedRunning = true, startedAt = now - STARTING_GRACE_MS - 1L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun graceDoesNotApplyWhenTheStartStampIsAheadOfTheClock() {
        runtime.state = MirrorRuntimeState(expectedRunning = true, startedAt = now + 5_000L)

        assertFalse(repository.isRunning())
    }

    @Test
    fun zombieProcessDuringGraceClearsThePidFileButWritesNoState() {
        runtime.state = MirrorRuntimeState(expectedRunning = true, startedAt = now - 500L)
        files.pidFile.writeText("123\n")
        writeProcStat(pid = 123, state = "Z")

        assertFalse(repository.isRunning())
        assertFalse(files.pidFile.exists())
        assertTrue(runtime.state.expectedRunning)
    }

    @Test
    fun liveProcessDuringGraceReportsRunning() {
        runtime.state = MirrorRuntimeState(expectedRunning = true, startedAt = now - 500L)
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
                selectR1Home = false,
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
                selectR1Home = false,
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
    fun aPadsOnlyLaunchUsesNoPrimary() {
        repository.start(
            MirrorStartRequest(
                source = "",
                target = "/dev/input/event2",
                homeAsBack = false,
                selectR1Home = false,
                playerOne = false,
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
        assertTrue(command.contains("'--no-primary'"))
        assertTrue(command.contains(" '--extra-source' '/dev/input/event10' '--slot' '2'"))
        assertFalse(command.contains(" '--hide-node'"))
        assertFalse(command.contains(" '--home-as-back'"))
    }

    @Test
    fun startExtractsBinaryAndLaunchesGuardedQuotedCommand() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = true,
                selectR1Home = true,
                virtualMouse = true,
                selectL1Back = true,
            ),
        )

        val binary = File(File(files.pidFile.parentFile, "bin"), "input_mirror")
        assertTrue(binary.exists())

        // Nothing runs, so there is nothing to stop.
        assertFalse(shell.executed.any { it.contains("kill") })
        val guard = shell.reads.single()
        assertTrue(guard.contains("echo BUSY"))
        assertTrue(guard.contains("echo CLEAR"))

        val command = shell.launchedDaemons.single()
        assertTrue(command.contains("'/dev/input/event9' '/dev/input/event2'"))
        assertTrue(command.contains(" '--home-as-back'"))
        assertTrue(command.contains(" '--select-r1-home'"))
        assertTrue(command.contains(" '--select-l1-back'"))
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
                selectR1Home = false,
                virtualMouse = true,
                selectL1Back = true,
                configGeneration = 3L,
            ),
        )

        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 3"))
        assertTrue(config.contains("\"select_l1_back\": true"))
        assertTrue(config.contains("\"home_as_back\": true"))
        assertTrue(config.contains("\"select_r1_home\": false"))
        assertTrue(config.contains("\"virtual_mouse\": true"))
    }

    /**
     * The flags in a request come from the snapshot the supervisor decided on. A toggle saved while
     * the launch was in flight has already advanced the stored generation; writing THAT number next
     * to the old flags had the daemon acknowledge a change it never received, so it was never pushed.
     */
    @Test
    fun startWritesTheRequestsGenerationNotTheLatestStoredOne() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                selectR1Home = false,
                configGeneration = 7L,
            ),
        )

        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 7"))
        assertFalse(config.contains("\"generation\": 8"))
    }

    /**
     * Start stops any prior daemon and relaunches. Pid/heartbeat are
     * cleared only after the guard proves CLEAR, then a new launch runs.
     */
    @Test
    fun startClearsPidHeartbeatAndRelaunchesWhenGuardSaysClear() {
        val replies = mutableListOf("BUSY", "CLEAR")
        shell.readResult = { replies.removeAt(0) }
        files.heartbeatFile.writeText("$now\n")
        files.pidFile.writeText("123\n")

        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                selectR1Home = false,
            ),
        )

        val guard = shell.reads.distinct().single()
        assertEquals("asked, then asked again once stopped", 2, shell.reads.size)
        assertTrue("clear/busy guard missing: $guard", guard.contains("echo CLEAR") && guard.contains("echo BUSY"))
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
                    selectR1Home = false,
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
                    selectR1Home = false,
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
                    selectR1Home = false,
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
                    selectR1Home = false,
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
                mirrorRuntimeRepository = runtime,
                files = files,
                nodeUniqs = { nodeUniqs },
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                uptimeNow = { now },
                procRoot = procRoot,
                sendCommand = { fifo, _ ->
                    poked = fifo
                    true
                },
            )

        val delivered =
            reloading.applyLiveSettings(
                MirrorSettings(configGeneration = 9L, homeAsBack = true, virtualMouse = false, selectL1Back = false),
                ControllerMapping(listOf(Binding(ControlRef.button(304), ControlRef.button(307)))),
            )

        assertTrue(delivered)
        assertEquals(files.controlFifo, poked)
        val config = files.configFile.readText()
        assertTrue(config.contains("\"generation\": 9"))
        assertTrue(config.contains("\"select_l1_back\": false"))
        assertTrue(config.contains("\"home_as_back\": true"))
        assertTrue(config.contains("\"virtual_mouse\": false"))
        assertTrue(config.contains("\"bindings\": [[0, 304, 0, 0, 307, 0]]"))
        // The reload must never travel through PServer: that queue is serialized process-wide, and
        // keeping a toggle off it is the whole reason the fifo exists.
        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun applyLiveSettingsCanTurnSelectL1BackOn() {
        val reloading =
            RootMirrorProcessRepository(
                mirrorRuntimeRepository = runtime,
                files = files,
                nodeUniqs = { nodeUniqs },
                shell = shell,
                nowMillis = { now },
                monoNow = { now },
                uptimeNow = { now },
                procRoot = procRoot,
                sendCommand = { _, _ -> true },
            )

        reloading.applyLiveSettings(MirrorSettings(selectL1Back = true), ControllerMapping(emptyList()))

        assertTrue(files.configFile.readText().contains("\"select_l1_back\": true"))
    }

    @Test
    fun startLeavesTheSelectL1FlagOutWhenItIsOff() {
        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                selectR1Home = false,
                selectL1Back = false,
            ),
        )

        assertFalse(shell.launchedDaemons.single().contains("--select-l1-back"))
    }

    @Test
    fun appliedConfigGenerationReadsTheDaemonsAcknowledgement() {
        files.heartbeatFile.writeText("$now\ngeneration 12\n")

        assertEquals(12L, repository.appliedConfigGeneration())
    }

    @Test
    fun daemonSeatsAreReadFromTheHeartbeat() {
        files.heartbeatFile.writeText("$now\nplayers pause - /dev/input/event12 - -\n")
        assertEquals(DaemonSeats(listOf(null, "/dev/input/event12", null, null), true), repository.daemonSeats())

        files.heartbeatFile.writeText("$now\ngeneration 12\n")
        assertNull(repository.daemonSeats())
    }

    @Test
    fun appliedConfigGenerationIsNullWhenTheDaemonNeverReportedOne() {
        // A daemon predating the ack: alive and beating, but with nothing to say about its config.
        files.heartbeatFile.writeText("$now\n")

        assertNull(repository.appliedConfigGeneration())
    }

    @Test
    fun aDaemonFromBeforeTheHandshakeIsIncompatible() {
        files.heartbeatFile.writeText("$now\ngeneration 12\n")

        assertEquals(DaemonHandshake(compatible = false), repository.daemonHandshake())
    }

    @Test
    fun theHandshakeReportsAMatchingProtocol() {
        files.heartbeatFile.writeText("$now\nformat 1\nprotocol 7\ngeneration 3\ncapabilities capture monitor\n")

        assertEquals(DaemonHandshake(compatible = true), repository.daemonHandshake())
    }

    @Test
    fun noFreshHeartbeatMeansNoHandshakeYet() {
        assertNull(repository.daemonHandshake())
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
        // Why a node could not be restored is printed, so it has to be kept, in a file the app owns.
        assertTrue(command, command.endsWith(" >>'${files.daemonLogFile.absolutePath}' 2>&1"))
        assertTrue(files.daemonLogFile.exists())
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
                selectR1Home = false,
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
                selectR1Home = false,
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
                selectR1Home = false,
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
                    selectR1Home = false,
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
        assertTrue(pids.contains("'$path'|'$path (deleted)'|"))
        assertTrue(stopMirrorCommand(files.installedBinary).startsWith(pids))
    }

    @Test
    fun stopThrowsWhenStopCommandIsNotDelivered() {
        shell.deliver = false

        assertThrows(IllegalStateException::class.java) { repository.stop() }
    }

    // -- helpers -------------------------------------------------------------------

    @Test
    fun healIsTriedAgainOnceTheBackoffHasPassed() {
        files.hiddenStateFile.writeText("/dev/input/event10 13 74\n")
        repository.healOrphanedHideNodes()

        mono += 3_600_000L
        repository.healOrphanedHideNodes()

        assertEquals(2, shell.executed.size)
    }

    @Test
    fun aHealThatSetsTheStateFileAsideIsNotReportedAsDone() {
        val state = files.hiddenStateFile
        for (kind in listOf("corrupt", "future")) {
            state.writeText("/dev/input/event10 13 74\n")
            shell.onExec = { assertTrue(state.renameTo(java.io.File("${state.path}.$kind-1"))) }

            assertFalse(kind, repository.healNow())
        }

        // A copy kept by an earlier heal does not fail a later one that restores everything.
        state.writeText("/dev/input/event10 13 74\n")
        shell.onExec = { state.writeText("") }
        assertTrue(repository.healNow())
    }

    @Test
    fun anUndeliveredHealLeavesTheNodesAndReportsIt() {
        files.hiddenStateFile.writeText("/dev/input/event10 13 74\n")
        shell.deliver = false

        assertFalse(repository.healNow())
        assertTrue(files.hiddenStateFile.readText().contains("event10"))
    }

    @Test
    fun theDaemonIsGoneOnlyWhenTheProbeSaysSo() {
        assertTrue(repository.isDaemonGone())
        shell.readResult = { "BUSY" }
        assertFalse(repository.isDaemonGone())
        shell.readResult = { "" }
        assertFalse(repository.isDaemonGone())
    }

    @Test
    fun startPassesTheIdentityOfEveryPadForTheDaemonToCheck() {
        nodeUniqs = mapOf("/dev/input/event9" to "AA:BB:CC:DD:EE:FF", "/dev/input/event12" to "serial2")

        repository.start(identifiedPads())

        val command = shell.launchedDaemons.single()
        assertTrue(
            command,
            command.contains(
                "'--source-vendor' '2dc8' '--source-product' '301b' '--source-uniq' 'aa:bb:cc:dd:ee:ff'",
            ),
        )
        assertTrue(
            command,
            command.contains("'--extra-vendor' '0057' '--extra-product' '2009' '--extra-uniq' 'serial2'"),
        )
        assertEquals("one read serves every pad", 1, uniqReads)
    }

    @Test
    fun aTwinWithoutAUniqueStringIsNeverAskedForTheRealPads() {
        // The sources are firmware twins: listed in /proc with an empty Uniq.
        nodeUniqs = mapOf("/dev/input/event9" to "", "/dev/input/event12" to "")

        repository.start(identifiedPads())
        repository.addExtraPads(identifiedPads().extraPads)

        val command = shell.launchedDaemons.single()
        assertFalse(command, command.contains("-uniq'"))
        assertTrue(command, command.contains("'--source-vendor' '2dc8'"))
        assertTrue(command, command.contains("'--extra-vendor' '0057'"))
        assertFalse(sent.single(), sent.single().contains("serial2"))
    }

    @Test
    fun anAddedPadWithItsOwnUniqueStringIsHeldToTheExpectedOne() {
        // Whatever sits at the path now reports a string, so the daemon can tell it from the pad.
        nodeUniqs = mapOf("/dev/input/event12" to "somebody-else")

        repository.addExtraPads(identifiedPads().extraPads)

        assertTrue(sent.single(), sent.single().contains("serial2"))
    }

    @Test
    fun aPadsOnlyLaunchSendsNoUniqueStringToATwin() {
        nodeUniqs = mapOf("/dev/input/event12" to "")

        repository.start(identifiedPads().copy(playerOne = false, source = ""))

        assertFalse(shell.launchedDaemons.single().contains("-uniq'"))
    }

    @Test
    fun aPausedControllerOneIsLaunchedWithItsOwnIdentityAndNodes() {
        val pads = identifiedPads()
        val held =
            ExtraPadSlot(
                slot = 1,
                source = "/dev/input/event9",
                sourceGuid = pads.sourceGuid,
                hideNodes = listOf("/dev/input/event10"),
            )

        repository.start(pads.copy(source = "", sourceGuid = null, playerOne = false, pausedPlayerOne = held))

        val command = shell.launchedDaemons.single()
        assertTrue(command, command.contains("'/dev/input/event9' '/dev/input/event2'"))
        assertTrue(command, command.contains("'--primary-paused'"))
        assertTrue(command, command.contains("'--source-vendor' '2dc8'"))
        assertTrue(command, command.contains("'--hide-node' '/dev/input/event10'"))
        assertFalse(command, command.contains("--no-primary"))
    }

    private fun identifiedPads() =
        MirrorStartRequest(
            source = "/dev/input/event9",
            target = "/dev/input/event2",
            homeAsBack = false,
            selectR1Home = false,
            // Product then vendor, as Android writes a controller guid.
            sourceGuid = "000000000000301b0000000000002dc8",
            sourceStableId = "uniq/aa:bb:cc:dd:ee:ff",
            extraPads =
                listOf(
                    ExtraPadSlot(
                        slot = 2,
                        source = "/dev/input/event12",
                        sourceGuid = "00000000000020090000000000000057",
                        sourceStableId = "uniq/serial2",
                    ),
                ),
        )

    @Test
    fun capturesAreReadWholeLinesAtATimeFromTheOffset() {
        files.captureFile.writeText("button 304\nbutt")

        val first = repository.readCaptures(0)
        assertEquals(listOf(CaptureResult.Button(304)), first.results)
        assertEquals("button 304\n".length.toLong(), first.offset)

        files.captureFile.appendText("on 305\n")
        val second = repository.readCaptures(first.offset)
        assertEquals(listOf(CaptureResult.Button(305)), second.results)

        // Cleared under the reader: start over rather than seek past the end.
        files.captureFile.writeText("button 306\n")
        assertEquals(listOf(CaptureResult.Button(306)), repository.readCaptures(second.offset).results)
    }

    @Test
    fun aLongCaptureLogIsStartedAgainOnceItHasBeenRead() {
        val line = "in 1 304 1\n"
        val lines = (CAPTURE_MAX_BYTES / line.length + 1).toInt()
        files.captureFile.writeText(line.repeat(lines) + "in 1 3")

        // Still being written, so nothing is moved from under it.
        val partial = repository.readCaptures(0)
        assertEquals(lines, partial.results.size)
        assertTrue(files.captureFile.exists())

        files.captureFile.appendText("05 1\n")
        val rest = repository.readCaptures(partial.offset)
        assertEquals(listOf(CaptureResult.Raw(1, 305, 1)), rest.results)
        assertEquals(0L, rest.offset)
        assertEquals(
            emptyList<String>(),
            files.captureFile.parentFile!!
                .list()!!
                .filter { "capture" in it },
        )

        files.captureFile.writeText("in 1 306 1\n")
        assertEquals(listOf(CaptureResult.Raw(1, 306, 1)), repository.readCaptures(rest.offset).results)
    }

    @Test
    fun movingControllersSendsTheSeatsOnceTheConfigIsWritten() {
        val pads = listOf(2 to 9, 1 to 12).map { (slot, event) -> ExtraPadSlot(slot, "/dev/input/event$event") }

        assertTrue(
            repository.arrange(
                MirrorSeats(pads, playerOnePaused = false),
                MirrorSettings(configGeneration = 6),
                ControllerMapping(),
                emptyMap(),
            ),
        )

        assertEquals(listOf("arrange forward /dev/input/event12 /dev/input/event9 - -\n"), sent)
        assertTrue(files.configFile.readText().contains("\"generation\": 6"))
    }

    @Test
    fun aMoveWithControllerOneWaitingSaysSo() {
        val pads = listOf(1 to 9, 2 to 12).map { (slot, event) -> ExtraPadSlot(slot, "/dev/input/event$event") }

        repository.arrange(MirrorSeats(pads, playerOnePaused = true), MirrorSettings(), ControllerMapping(), emptyMap())
        repository.arrange(
            MirrorSeats(pads.drop(1), playerOnePaused = true),
            MirrorSettings(),
            ControllerMapping(),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "arrange pause /dev/input/event9 /dev/input/event12 - -\n",
                "arrange pause - /dev/input/event12 - -\n",
            ),
            sent,
        )
    }

    @Test
    fun captureAndMonitorCommandsNameTheirPlayer() {
        repository.beginCapture(CaptureKind.PRESS, 1)
        repository.beginCapture(CaptureKind.BUTTON, 2)
        repository.endCapture(2)
        repository.endCapture(1)
        repository.beginMonitor(3)
        repository.endMonitor(1)
        repository.beginMonitor(1)
        repository.endMonitor(3)
        repository.addExtraPads(listOf(ExtraPadSlot(slot = 2, source = "/dev/input/event12")))

        assertEquals(
            listOf(
                ControlCommand.CapturePress,
                ControlCommand.SlotCapture(2, SlotCaptureWant.BUTTON),
                ControlCommand.SlotCapture(2, SlotCaptureWant.OFF),
                ControlCommand.CaptureOff,
                ControlCommand.SlotMonitor(3, true),
                ControlCommand.MonitorOff,
                ControlCommand.MonitorOn,
                ControlCommand.SlotMonitor(3, false),
                ControlCommand.AddExtra(ExtraSource(path = "/dev/input/event12", slot = 2)),
            ).map { it.line },
            sent,
        )
    }

    @Test
    fun theOtherPlayersMappingsReachTheConfigOnStartAndOnALiveChange() {
        val second = mapOf(2 to ControllerMapping(listOf(Binding(ControlRef.button(304), ControlRef.button(307)))))
        val third = mapOf(3 to ControllerMapping(listOf(Binding(ControlRef.button(305), ControlRef.button(308)))))

        repository.start(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                homeAsBack = false,
                selectR1Home = false,
                extraMappings = second,
            ),
        )
        val started = files.configFile.readText()
        assertTrue(started, started.contains("[0, 304, 0, 0, 307, 0]"))

        repository.applyLiveSettings(MirrorSettings(), ControllerMapping(), third)
        val applied = files.configFile.readText()
        assertTrue(applied, applied.contains("[0, 305, 0, 0, 308, 0]"))
        assertFalse(applied, applied.contains("[0, 304, 0, 0, 307, 0]"))
    }

    private fun writeHeartbeat(ageMs: Long) {
        files.heartbeatFile.writeText("${now - ageMs}\n")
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
        assertEquals(CaptureResult.Raw(1, 304, 1), parseCaptureLine("in 1 304 1"))
        assertEquals(CaptureResult.Raw(3, 17, -1), parseCaptureLine("in 3 17 -1"))
        assertEquals(CaptureResult.Press(axis = false, 317, 0, down = true), parseCaptureLine("down button 317"))
        assertEquals(CaptureResult.Press(axis = true, 0, -1, down = false), parseCaptureLine("up axis 0 -1"))
        assertEquals(null, parseCaptureLine("down axis 0"))
        assertEquals(null, parseCaptureLine("in 3 17"))
        assertEquals(CaptureResult.Button(304), parseCaptureLine("button 304"))
        assertEquals(CaptureResult.AxisButton(304, -1), parseCaptureLine("axis_button 304 -1"))
        assertEquals(CaptureResult.Stick(0, 1, 1, -1), parseCaptureLine("stick 0 1 1 -1"))
        assertEquals(null, parseCaptureLine("button"))
        assertEquals(null, parseCaptureLine("stick 0 1"))
    }

    private companion object {
        val FAKE_BINARY = "fake-binary".toByteArray()
    }

    @Test
    fun anAxisRestLineIsReadAndAMalformedOneIsSkipped() {
        assertEquals(CaptureResult.Rest(3, 32_768), parseCaptureLine("rest 3 32768"))
        assertNull(parseCaptureLine("rest 3 centre"))
    }

    @Test
    fun aCaptureLineThatIsNotWholeIsSkipped() {
        val broken =
            listOf(
                "",
                "button x",
                "press 304",
                "axis_button x 1",
                "axis_button 4 x",
                "axis_button 4",
                "stick 0 1 x 1",
                "press 0 1 1 1",
                "out 1 305",
                "down button x",
                "sideways button 304",
                "down wheel 304",
                "down axis x 1",
                "down axis 0 x",
                "down wheel 0 1",
                "sideways axis 0 1",
                "in 1 x 1",
                "rest x 0",
                "rest 3",
            )
        for (line in broken) assertNull("line '$line'", parseCaptureLine(line))
        assertEquals(CaptureResult.Press(axis = false, 304, 0, down = false), parseCaptureLine("  up  button 304 "))
    }

    @Test
    fun aLiveSettingsChangeTheDaemonNeverHearsAboutIsReported() {
        val deaf =
            RootMirrorProcessRepository(
                mirrorRuntimeRepository = runtime,
                files = files,
                nodeUniqs = { nodeUniqs },
                shell = shell,
                nowMillis = { now },
                monoNow = { mono },
                uptimeNow = { now },
                procRoot = procRoot,
                sendCommand = { _, _ -> false },
            )

        assertFalse(deaf.applyLiveSettings(MirrorSettings(), ControllerMapping(emptyList()), emptyMap()))
        val seats = MirrorSeats(listOf(ExtraPadSlot(1, "/dev/input/event9")), playerOnePaused = false)
        assertFalse(deaf.arrange(seats, MirrorSettings(), ControllerMapping(emptyList()), emptyMap()))
    }
}
