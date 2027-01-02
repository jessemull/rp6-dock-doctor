package com.odininputmirror.ui

/** For tests that never save or restore a backup. */
internal val NoBackup =
    BackupActions(
        export = { error("not saved here") },
        check = { error("not read here") },
        restore = { error("not restored here") },
        list = { error("not listed here") },
        read = { error("not read here") },
    )
