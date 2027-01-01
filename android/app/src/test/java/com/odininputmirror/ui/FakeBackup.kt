package com.odininputmirror.ui

/** For tests that never save or restore a backup. */
internal val NoBackup =
    BackupActions({ error("not saved here") }, { error("not read here") }, { error("not restored here") })
