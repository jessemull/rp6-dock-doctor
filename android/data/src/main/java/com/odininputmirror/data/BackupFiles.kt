package com.odininputmirror.data

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Under Downloads: where a file manager or a PC over USB finds what the app saves, and an uninstall leaves it. */
const val DOWNLOAD_FOLDER = "Rp6DockDoctor"

/** When a file was saved, in its name. */
const val DOWNLOAD_STAMP = "yyyyMMdd-HHmmss"

private val BACKUP_NAME = Regex("""rp6-dock-doctor-backup-(\d{8}-\d{6})\.json""")

/** When a backup the app named was saved, or null for a file named otherwise. */
fun backupSavedAt(name: String): Date? =
    BACKUP_NAME.matchEntire(name)?.let { match ->
        SimpleDateFormat(DOWNLOAD_STAMP, Locale.US).parse(match.groupValues[1], ParsePosition(0))
    }

/**
 * The backups in [folder], under Downloads. Read as root: Android shows an app only the files it made
 * itself, so after a reinstall, or for one copied from a PC, it would show none.
 */
class BackupFiles internal constructor(
    private val shell: MirrorShell,
    private val folder: String,
) {
    private class Found(
        val name: String,
        val savedMs: Long,
    )

    /**
     * The names of the files that are backups of this app, newest first. One root command for them all,
     * as each takes about 0.1 s. Files too large for a backup are left out, as is anything but a plain file.
     */
    fun list(): List<String> {
        val started = System.nanoTime()
        // Not to be guessed by a file, which could otherwise pass part of itself off as another one.
        val mark = "/${UUID.randomUUID()}"
        val output = shell.read(listCommand(mark))
        // The last mark tells an empty folder from a command that did not run or was cut short.
        check(output.endsWith("\n$mark")) { "The backups could not be listed" }
        val files = output.removeSuffix("\n$mark").split("\n$mark ").drop(1)
        val backups = files.mapNotNull(::backup).sortedByDescending { it.savedMs }
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        AppLog.i(TAG, "Found ${backups.size} backups among ${files.size} files in $tookMs ms")
        return backups.take(MOST).map { it.name }
    }

    private fun listCommand(mark: String): String {
        val candidates =
            "find ${folder.shellQuote()} -maxdepth 1 -type f -name '*$SUFFIX' " +
                "-size -${SettingsBackup.MAX_BYTES + 1}c -exec grep -l ${SettingsBackup.APP_NAME} {} +"
        val each = "printf '\\n$mark %s %s\\n' \"\$(date -r \"\$f\" +%s)\" \"\${f##*/}\"; cat \"\$f\""
        return "$candidates | while IFS= read -r f; do $each; done | head -c $MOST_BYTES; printf '\\n$mark'"
    }

    // [file] is the time it was last written, its name, and on the next lines its text.
    private fun backup(file: String): Found? {
        val (written, name) = file.substringBefore('\n').split(' ', limit = 2).takeIf { it.size == 2 } ?: return null
        if (!SettingsBackup.isBackup(file.substringAfter('\n', ""))) return null
        // The date the list shows, which a copy of the file keeps.
        val savedMs = backupSavedAt(name)?.time ?: TimeUnit.SECONDS.toMillis(written.toLongOrNull() ?: 0L)
        return Found(name, savedMs)
    }

    /** The text of [name], one of [list]. Of a file that has since grown too large, enough to be refused. */
    fun read(name: String): String {
        require('/' !in name)
        val path = "$folder/$name".shellQuote()
        val text = "head -c ${SettingsBackup.MAX_BYTES + 1} $path"
        val output = shell.read("[ -f $path ] && [ ! -L $path ] && $text && printf '$END'")
        check(output.endsWith(END)) { "The backup could not be read" }
        return output.removeSuffix(END)
    }

    private companion object {
        const val TAG = "BackupFiles"
        const val END = "/end"
        const val SUFFIX = ".json"
        const val MOST = 100

        /** Hundreds of real backups, and no more than the app can hold in memory. */
        const val MOST_BYTES = 10_000_000
    }
}
