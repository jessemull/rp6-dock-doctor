package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ExtrasKeeperTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val shell = RecordingShell()
    private var uptimeMs = 1_000_000L
    private var monoMs = 0L

    private fun keeper(files: InputMirrorFiles) =
        ExtrasKeeper(files, shell, uptimeNow = { uptimeMs }, monoNow = { monoMs })

    private fun files() = InputMirrorFiles(temp.root) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }

    @Test
    fun startsTheKeeperFromItsOwnBinaryWithItsOwnFiles() {
        val files = files()
        keeper(files).ensureRunning()

        val command = shell.launchedDaemons.single()
        val binary = File(File(temp.root, "bin"), "rp6dd_keeper")
        assertTrue(command.contains(binary.absolutePath))
        assertTrue(binary.isFile)
        assertTrue(command.contains("'--keeper'"))
        assertTrue(command.contains(files.restorePlanFile.absolutePath))
        assertTrue(command.contains(files.keeperHeartbeatFile.absolutePath))
        // Never the mirror's pid or heartbeat: the mirror's liveness checks must not see the keeper.
        assertTrue(!command.contains(files.heartbeatFile.absolutePath))
        assertTrue(shell.executed.any { it.contains("pidof rp6dd_keeper") })
    }

    @Test
    fun theDaemonLogExistsBeforeRootIsAskedToAppendToIt() {
        val files = files()
        var existedAtLaunch = false
        val observing =
            object : MirrorShell by shell {
                override fun launchDaemon(
                    command: String,
                    binary: File,
                ): Boolean {
                    existedAtLaunch = files.daemonLogFile.exists()
                    return true
                }
            }

        ExtrasKeeper(files, observing, uptimeNow = { uptimeMs }, monoNow = { monoMs }).ensureRunning()

        assertTrue(existedAtLaunch)
    }

    @Test
    fun aBeatingKeeperIsLeftAlone() {
        val files = files()
        files.ensureKeeperInstalled()
        files.keeperHeartbeatFile.writeText("${uptimeMs - 1_000}\n")
        keeper(files).ensureRunning()
        assertTrue(shell.launchedDaemons.isEmpty())
    }

    @Test
    fun aKeeperFromAnOlderBuildIsReplacedOnce() {
        InputMirrorFiles(temp.root) { ByteArrayInputStream(byteArrayOf(9)) }.ensureKeeperInstalled()
        val files = files()
        files.keeperHeartbeatFile.writeText("${uptimeMs - 1_000}\n")
        val keeper = keeper(files)

        shell.deliver = false
        keeper.ensureRunning()
        assertTrue(shell.launchedDaemons.isEmpty())

        shell.deliver = true
        monoMs += 30_000
        keeper.ensureRunning()
        keeper.ensureRunning()
        assertEquals(1, shell.launchedDaemons.size)
        assertEquals(1, shell.executed.count { it.startsWith("rm -f ") })
        assertTrue(files.isInstalledKeeperCurrent())
    }

    @Test
    fun aKeeperThatWillNotStayUpIsRetriedSlowly() {
        val files = files()
        val keeper = keeper(files)
        keeper.ensureRunning()
        monoMs += 5_000
        keeper.ensureRunning()
        assertEquals(1, shell.launchedDaemons.size)
        monoMs += 30_000
        keeper.ensureRunning()
        assertEquals(2, shell.launchedDaemons.size)
    }

    @Test
    fun stopSignalsOnlyTheKeeper() {
        val files = files()
        files.keeperPidFile.writeText("42\n")
        keeper(files).stop()
        assertTrue(shell.executed.any { it.contains("pidof rp6dd_keeper") && it.contains("kill -TERM") })
        assertTrue(shell.executed.none { it.contains("pidof input_mirror") })
    }

    @Test
    fun stopWithNothingRunningDoesNotReachPServer() {
        keeper(files()).stop()
        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun anUnavailableShellDoesNotLaunchTheKeeper() {
        shell.available = false
        keeper(files()).ensureRunning()
        assertTrue(shell.launchedDaemons.isEmpty())
        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun anUndeliveredStopNeitherLaunchesASecondKeeperNorForgetsTheFirst() {
        val files = files()
        files.keeperPidFile.writeText("42\n")
        shell.deliver = false

        keeper(files).ensureRunning()
        keeper(files).stop()

        assertTrue(shell.launchedDaemons.isEmpty())
        assertTrue(shell.executed.none { it.startsWith("rm -f ") })
    }
}
