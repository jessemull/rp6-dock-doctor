package com.odininputmirror.data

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
    private var wallMs = 1_000_000L
    private var monoMs = 0L

    private fun keeper(files: InputMirrorFiles) =
        ExtrasKeeper(files, shell, nowMillis = { wallMs }, monoNow = { monoMs })

    private fun files() = InputMirrorFiles(temp.root) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }

    @Test
    fun startsTheKeeperFromItsOwnBinaryWithItsOwnFiles() {
        val files = files()
        keeper(files).ensureRunning()

        assertEquals(1, shell.launches.size)
        val (command, binary) = shell.launches.single()
        assertEquals(File(File(temp.root, "bin"), "rp6dd_keeper"), binary)
        assertTrue(binary.isFile)
        assertTrue(command.contains("'--keeper'"))
        assertTrue(command.contains(files.restorePlanFile.absolutePath))
        assertTrue(command.contains(files.keeperHeartbeatFile.absolutePath))
        // Never the mirror's pid or heartbeat: the mirror's liveness checks must not see the keeper.
        assertTrue(!command.contains(files.heartbeatFile.absolutePath))
        assertTrue(shell.execs.any { it.contains("pidof rp6dd_keeper") })
    }

    @Test
    fun aBeatingKeeperIsLeftAlone() {
        val files = files()
        files.keeperHeartbeatFile.writeText("1\n")
        files.keeperHeartbeatFile.setLastModified(wallMs - 1_000)
        keeper(files).ensureRunning()
        assertTrue(shell.launches.isEmpty())
    }

    @Test
    fun aKeeperThatWillNotStayUpIsRetriedSlowly() {
        val files = files()
        val keeper = keeper(files)
        keeper.ensureRunning()
        monoMs += 5_000
        keeper.ensureRunning()
        assertEquals(1, shell.launches.size)
        monoMs += 30_000
        keeper.ensureRunning()
        assertEquals(2, shell.launches.size)
    }

    @Test
    fun stopSignalsOnlyTheKeeper() {
        val files = files()
        files.keeperPidFile.writeText("42\n")
        keeper(files).stop()
        assertTrue(shell.execs.any { it.contains("pidof rp6dd_keeper") && it.contains("kill -TERM") })
        assertTrue(shell.execs.none { it.contains("pidof input_mirror") })
    }

    @Test
    fun stopWithNothingRunningDoesNotReachPServer() {
        keeper(files()).stop()
        assertTrue(shell.execs.isEmpty())
    }

    @Test
    fun anUnavailableShellDoesNotLaunchTheKeeper() {
        shell.available = false
        keeper(files()).ensureRunning()
        assertTrue(shell.launches.isEmpty())
        assertTrue(shell.execs.isEmpty())
    }

    private class RecordingShell : MirrorShell {
        val execs = mutableListOf<String>()
        val launches = mutableListOf<Pair<String, File>>()
        var available = true
        override val isAvailable: Boolean
            get() = available

        override fun exec(command: String): Boolean {
            execs += command
            return true
        }

        override fun read(command: String) = ""

        override fun launchDaemon(
            command: String,
            binary: File,
        ): Boolean {
            launches += command to binary
            return true
        }
    }
}
