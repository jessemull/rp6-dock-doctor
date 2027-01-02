package com.odininputmirror.data

/**
 * The backups in [folder], under Downloads. Read as root: Android shows an app only the files it made
 * itself, so after a reinstall, or for one copied from a PC, it would show none.
 */
class BackupFiles internal constructor(
    private val shell: MirrorShell,
    private val folder: String,
) {
    /** The names of the files that are backups of this app, newest first. */
    fun list(): List<String> {
        val lines = shell.read("cd ${folder.shellQuote()} && ls -1t; echo $END").lines().filter { it.isNotEmpty() }
        // Its own last line tells an empty folder from a command that did not run.
        check(lines.lastOrNull() == END) { "The backups could not be listed" }
        return lines
            .dropLast(1)
            .filter { it.endsWith(SUFFIX) && '/' !in it }
            .take(MOST)
            .filter { SettingsBackup.isBackup(read(it)) }
    }

    /** The text of [name], one of [list]. Of a file too large for a backup, enough to be refused as one. */
    fun read(name: String): String {
        require('/' !in name)
        return shell.read("head -c ${SettingsBackup.MAX_BYTES + 1} ${"$folder/$name".shellQuote()}")
    }

    private companion object {
        const val END = "/end"
        const val SUFFIX = ".json"
        const val MOST = 100
    }
}
