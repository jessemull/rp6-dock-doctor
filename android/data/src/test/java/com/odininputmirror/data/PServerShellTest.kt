package com.odininputmirror.data

import com.odininputmirror.domain.model.PrivilegedServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PServerShellTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun testShell(
        pserver: PServerTransactor,
        appUid: Int = APP_UID,
    ) = PServerShell(filesDir = temp.root, pserver = pserver, oldStagingDir = temp.root, appUid = appUid)

    @Test
    fun everyCommandRunsUnderTimeout() {
        val fake = FakeTransactor { "" }
        val shell = testShell(fake)
        shell.exec("true")
        shell.readFirstLine("echo hi")
        shell.read("echo hi")
        shell.launchDaemon("/bin/input_mirror", File("/bin/input_mirror"))
        assertTrue(fake.commands.isNotEmpty())
        fake.commands.forEach { assertTrue(it, it.startsWith("/system/bin/timeout -s KILL 20 sh ")) }
    }

    @Test
    fun noCommandSentExceedsTheServiceLimitAndLongOnesStillRun() {
        val fake = FakeTransactor { inner -> "OUT:${inner.length}" }
        val shell = testShell(fake)
        val long = "echo " + "x".repeat(400)

        assertEquals("OUT:${long.length}", shell.read(long))
        shell.exec(long)

        fake.commands.forEach { assertTrue(it, it.toByteArray().size <= PServerShell.MAX_COMMAND_BYTES) }
        assertTrue(temp.root.listFiles { f -> f.name.startsWith(PServerShell.COMMAND_SCRIPT_PREFIX) }!!.isEmpty())
    }

    @Test
    fun boundedKeepsTheCommandIntactThroughTheShell() {
        val command = """printf '%s|' 'a b' "it's" "${'$'}((1+1))"; echo"""
        val wrapped = PServerShell.bounded(command)
        val prefix = "/system/bin/timeout -s KILL ${PServerShell.COMMAND_TIMEOUT_S} "
        assertTrue(wrapped.startsWith(prefix))
        val process = ProcessBuilder("/bin/sh", "-c", wrapped.removePrefix(prefix)).start()
        val out = process.inputStream.bufferedReader().readText()
        process.waitFor()
        assertEquals("a b|it's|2|\n", out)
    }

    @Test
    fun readReturnsThisCallsOwnOutput() {
        val shell = testShell(FakeTransactor { inner -> "OUT:$inner" })

        assertEquals("OUT:hello", shell.read("hello"))
        assertEquals("OUT:world", shell.read("world"))
    }

    @Test
    fun eachReadUsesAUniqueStagingFile() {
        val fake = FakeTransactor { "x" }
        val shell = testShell(fake)

        shell.read("a")
        shell.read("b")
        shell.read("c")

        // No shared file, so concurrent callers can't clobber one another.
        assertEquals(3, fake.writtenPaths.size)
        assertEquals(3, fake.writtenPaths.toSet().size)
    }

    @Test
    fun readReturnsEmptyWhenTransactFails() {
        val shell = testShell(FakeTransactor(succeed = false) { "unwritten" })

        assertEquals("", shell.read("cmd"))
    }

    @Test
    fun failedReadDoesNotLeakAPriorCallsOutput() {
        // With a shared staging file, a failed transact would leave the previous call's content to be
        // read as if fresh. Unique files make it "" instead.
        val fake = FakeTransactor { "FIRST" }
        val shell = testShell(fake)

        assertEquals("FIRST", shell.read("cmd1"))
        fake.succeed = false
        assertEquals("", shell.read("cmd2"))
    }

    @Test
    fun aReadIsOneRootCommandAndLeavesNothingBehind() {
        val fake = FakeTransactor { "data" }

        assertEquals("data", testShell(fake).read("cmd"))

        assertEquals(1, fake.commands.size)
        assertEquals(emptyList<String>(), temp.root.list()!!.toList())
    }

    @Test
    fun aFailedReadLeavesNothingBehind() {
        testShell(FakeTransactor(succeed = false) { "data" }).read("cmd")

        assertEquals(emptyList<String>(), temp.root.list()!!.toList())
    }

    @Test
    fun theFileIsTheAppsOwnBeforeRootWritesToIt() {
        var madeFirst = false
        val fake =
            FakeTransactor {
                madeFirst =
                    temp.root
                        .list()!!
                        .single()
                        .startsWith("pserver_read_")
                "data"
            }

        testShell(fake).read("cmd")

        assertTrue(madeFirst)
        assertFalse(fake.unwrapped.single().contains("chmod"))
    }

    @Test
    fun theDeviceListReadsFitInOneCommandWithoutAScript() {
        val onDevice = "/data/user/0/com.jessemull.rp6dockdoctor.benchmark/files/pserver_read_1234567.out"
        for (command in listOf("cat /proc/bus/input/devices", "dumpsys input")) {
            val sent = PServerShell.bounded("($command) > ${onDevice.shellQuote()} 2>/dev/null")
            assertTrue(sent, sent.toByteArray().size <= PServerShell.MAX_COMMAND_BYTES)
        }
    }

    @Test
    fun sweepRemovesWhatACutShortReadLeft() {
        val left = File(temp.root, "pserver_read_7.out").apply { writeText("stale") }
        val other = File(temp.root, "settings.json").apply { writeText("kept") }

        testShell(FakeTransactor { "data" }).sweepReadStaging()

        assertFalse(left.exists())
        assertTrue(other.exists())
    }

    @Test
    fun sweepRemovesALeftoverStagingFile() {
        File(temp.root, "rp6dockdoctor_pserver_${APP_UID}_99.out").writeText("stale")

        testShell(FakeTransactor { "data" }).sweepReadStaging()

        assertFalse(File(temp.root, "rp6dockdoctor_pserver_${APP_UID}_99.out").exists())
    }

    @Test
    fun sweepLeavesTheOtherInstalledAppsStagingFiles() {
        val other = File(temp.root, "rp6dockdoctor_pserver_${APP_UID + 1}_3.out").apply { writeText("in flight") }
        val fake = FakeTransactor { "data" }

        testShell(fake).sweepReadStaging()

        assertTrue(other.exists())
        assertTrue(fake.unwrapped.single().contains("rp6dockdoctor_pserver_${APP_UID}_*"))
    }

    @Test
    fun launchDaemonBackgroundsTheScriptAndWaitsForTheProcess() {
        val fake = FakeTransactor { "" }
        val shell = testShell(fake)

        val binary = File("/data/bin/input_mirror")
        assertTrue(shell.launchDaemon("nice -n -20 /data/bin/input_mirror /dev/input/event9 /dev/input/event2", binary))

        val command = fake.unwrapped.single()
        assertTrue(command.contains("sh "))
        assertTrue(command.contains(" </dev/null >/dev/null 2>&1 & "))
        assertTrue(command.contains(ownDaemonPids(binary)))
        assertFalse(command.contains("! pidof input_mirror"))
        val script = File(temp.root, "pserver_daemon.sh")
        assertTrue(script.readText().contains("nice -n -20 /data/bin/input_mirror"))
        assertFalse(File(temp.root, "pserver_daemon.sh.tmp").exists())
    }

    @Test
    fun statusComesFromTheTransactorSoAccessDeniedIsNotReportedAsAbsent() {
        val denied =
            object : PServerTransactor {
                override val isAvailable = false
                override val status = PrivilegedServiceStatus.AccessDenied

                override fun executeAsRoot(command: String): Result<String?> = Result.failure(SecurityException())
            }
        val unresponsive =
            object : PServerTransactor {
                override val isAvailable = false
                override val isRegisteredButUnresponsive = true

                override fun executeAsRoot(command: String): Result<String?> = Result.failure(SecurityException())
            }

        assertEquals(PrivilegedServiceStatus.AccessDenied, testShell(denied).status)
        assertEquals(PrivilegedServiceStatus.Unresponsive, testShell(unresponsive).status)
        assertEquals(PrivilegedServiceStatus.Available, testShell(FakeTransactor { "" }).status)
    }
}

private const val APP_UID = 10234

/**
 * Simulates PServerBinder: on success, parses the `> '<path>'` redirect out of the wrapped command
 * and writes the (simulated) command output there, exactly as the real service's shell would.
 */
private class FakeTransactor(
    var succeed: Boolean = true,
    private val output: (innerCommand: String) -> String,
) : PServerTransactor {
    val writtenPaths = mutableListOf<String>()

    override val isAvailable: Boolean = true

    val commands = mutableListOf<String>()
    val unwrapped = mutableListOf<String>()

    override fun executeAsRoot(wrapped: String): Result<String?> {
        commands += wrapped
        if (!succeed) return Result.failure(IllegalStateException("transact failed"))
        val command = unwrap(wrapped)
        unwrapped += command
        val path = Regex("> '([^']*)'").find(command)?.groupValues?.get(1)
        val inner = Regex("^\\((.*)\\) > '").find(command)?.groupValues?.get(1)
        if (path != null && inner != null) {
            writtenPaths += path
            File(path).writeText(output(inner))
        }
        Regex("rm -f '([^']+)'(/(\\S+)\\*\\S*)?").find(command)?.let(::remove)
        return Result.success(null)
    }

    private fun remove(match: MatchResult) {
        val target = match.groupValues[1]
        val suffix = match.groupValues[2]
        if (suffix.contains('*')) {
            File(target).listFiles()?.forEach { file ->
                if (file.name.startsWith(match.groupValues[3]) && file.name.endsWith(".out")) {
                    file.delete()
                }
            }
        } else {
            File(target).delete()
        }
    }

    /** The command inside `timeout ... sh -c '<command>'`, unquoted. */
    private fun unwrap(wrapped: String): String {
        Regex("KILL \\d+ sh '([^']+)'$").find(wrapped)?.let { return File(it.groupValues[1]).readText().trimEnd() }
        if (" sh -c " !in wrapped) return wrapped
        val quoted = wrapped.substringAfter(" sh -c ")
        return quoted.removePrefix("'").removeSuffix("'").replace("'\"'\"'", "'")
    }
}
