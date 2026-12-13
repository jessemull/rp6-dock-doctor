package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.data.shellQuote
import com.odininputmirror.domain.pack.SettingsPermit

/**
 * Builds fixed privileged commands for [HookRunner]. No caller-supplied shell fragments — only
 * discrete parameters that are validated against pack permit lists before execution.
 */
internal class PrivilegedHookShell(private val shell: MirrorShell) {
    fun forceStop(packageName: String): Boolean =
        shell.exec("am force-stop ${packageName.shellQuote()}")

    fun launch(packageName: String): Boolean =
        shell.exec(
            "monkey -p ${packageName.shellQuote()} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1",
        )

    fun setprop(key: String, value: String): Boolean =
        shell.exec("setprop ${key.shellQuote()} ${value.shellQuote()}")

    fun settingsPut(permit: SettingsPermit, value: String): Boolean =
        shell.exec(
            "settings put ${permit.namespace.shellQuote()} ${permit.key.shellQuote()} ${value.shellQuote()}",
        )

    fun readSettings(permit: SettingsPermit): String =
        shell.read("settings get ${permit.namespace.shellQuote()} ${permit.key.shellQuote()}").trim()

    fun readSetprop(key: String): String =
        shell.read("getprop ${key.shellQuote()}").trim()
}