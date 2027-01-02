package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class BackupFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder("it's here") }
    private val files by lazy { BackupFiles(RealShell, dir.path) }

    private object RealShell : MirrorShell {
        override val isAvailable = true

        override fun exec(command: String) = error("only reads")

        override fun read(command: String): String {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(false).start()
            return process.inputStream
                .bufferedReader()
                .readText()
                .also { process.waitFor(5, TimeUnit.SECONDS) }
        }

        override fun launchDaemon(
            command: String,
            binary: File,
        ) = error("only reads")
    }

    private fun file(
        name: String,
        text: String,
        day: Int,
    ) = File(dir, name).apply {
        writeText(text)
        setLastModified(TimeUnit.DAYS.toMillis(day.toLong()))
    }

    @Test
    fun onlyBackupFilesAreListedNewestFirst() {
        file("old.json", BACKUP, day = 1)
        file("a name's \$(touch x).json", BACKUP, day = 3)
        file("report.txt", BACKUP, day = 2)
        assertEquals(listOf("a name's \$(touch x).json", "old.json"), files.list())
    }

    @Test
    fun aFileThatIsNotABackupIsNotListed() {
        file("good.json", BACKUP, day = 1)
        file("text.json", "holiday photos", day = 2)
        file("empty.json", "", day = 3)
        file("other app.json", """{"app": "something-else"}""", day = 4)
        file("cut short.json", BACKUP.dropLast(1), day = 5)
        file("huge.json", BACKUP.dropLast(1) + " ".repeat(SettingsBackup.MAX_BYTES) + "}", day = 6)
        assertEquals(listOf("good.json"), files.list())
    }

    @Test
    fun aNameIsNeverRunAsACommand() {
        val name = "a name's \$(touch x).json"
        file(name, "the backup", day = 1)
        assertEquals("the backup", files.read(name))
        assertEquals(listOf(name), dir.list()?.toList())
    }

    @Test
    fun anEmptyOrMissingFolderHasNoBackups() {
        assertEquals(emptyList<String>(), files.list())
        assertEquals(emptyList<String>(), BackupFiles(RealShell, "${dir.path}/none").list())
    }

    @Test
    fun aListThatNeverRanIsAFailure() {
        val silent =
            object : MirrorShell by RealShell {
                override fun read(command: String) = ""
            }
        assertThrows(IllegalStateException::class.java) { BackupFiles(silent, dir.path).list() }
    }

    @Test
    fun aHugeFileIsReadOnlyFarEnoughToBeRefused() {
        file("huge.json", "x".repeat(SettingsBackup.MAX_BYTES * 2), day = 1)
        assertEquals(SettingsBackup.MAX_BYTES + 1, files.read("huge.json").length)
    }

    @Test
    fun aNameCannotLeaveTheFolder() {
        assertThrows(IllegalArgumentException::class.java) { files.read("../other.json") }
    }

    private companion object {
        const val BACKUP = """{"app": "rp6-dock-doctor", "format": 1}"""
    }
}
