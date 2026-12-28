package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class OwnDaemonPidsTest {
    // The command run by a real shell, with pidof and readlink standing in for the device's: the
    // configured path leads to [resolved], and each running process reports its own executable.
    private fun matched(
        resolved: String,
        vararg running: Pair<Int, String>,
    ): String {
        val exes = running.joinToString("") { (pid, exe) -> "/proc/$pid/exe) echo '$exe';; " }
        val script =
            "pidof() { echo ${running.joinToString(" ") { it.first.toString() }}; }; " +
                "readlink() { if [ \"$1\" = -f ]; then echo '$resolved'; return; fi; " +
                "case \"$1\" in $exes esac; }; " +
                ownDaemonPids(File("/data/user/0/app/files/input_mirror")) + "; echo $" + "pids"
        val process = ProcessBuilder("sh", "-c", script).start()
        return process.inputStream
            .bufferedReader()
            .readText()
            .trim()
            .also { process.waitFor() }
    }

    @Test
    fun theDaemonMatchesUnderEitherSpellingOfItsPath() {
        assertEquals(
            "1 2 3",
            matched(
                "/data/data/app/files/input_mirror",
                1 to "/data/user/0/app/files/input_mirror",
                2 to "/data/data/app/files/input_mirror",
                3 to "/data/data/app/files/input_mirror (deleted)",
                4 to "/data/data/other/files/input_mirror",
            ),
        )
    }

    @Test
    fun aPathThatCannotBeResolvedMatchesNoUnreadableProcess() {
        assertEquals("", matched("", 1 to ""))
    }
}
