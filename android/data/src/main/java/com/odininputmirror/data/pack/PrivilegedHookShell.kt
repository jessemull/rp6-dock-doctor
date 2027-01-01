package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.data.shellQuote
import com.odininputmirror.domain.pack.SettingsPermit

/**
 * Builds fixed privileged commands for [HookRunner]. No caller-supplied shell fragments — only
 * discrete parameters that are validated against pack permit lists before execution.
 */
internal class PrivilegedHookShell(
    private val shell: MirrorShell,
    /** The launcher activity of a package as "package/class", or null when it has none. */
    private val launcherComponent: (String) -> String? = { null },
) {
    fun forceStop(packageName: String): Boolean = shell.exec("am force-stop ${packageName.shellQuote()}")

    /**
     * Open [packageName] from its launcher activity. Not with `monkey`, which unfreezes rotation on
     * exit and so turns auto-rotate on.
     */
    fun launch(packageName: String): Boolean {
        val component = launcherComponent(packageName) ?: return false
        return shell.exec(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                "-n ${component.shellQuote()} >/dev/null 2>&1",
        )
    }

    /** The package of the app on screen, or null when the read fails. */
    fun foregroundPackage(): String? {
        val line = shell.read("dumpsys activity activities | grep -m 1 ResumedActivity")
        return RESUMED_PACKAGE.find(line)?.groupValues?.get(1)
    }

    /** Returns false when [key] is not on the device pack permit list. */
    fun setprop(
        key: String,
        value: String,
        permitted: Set<String>,
    ): Boolean {
        if (key !in permitted) return false
        return shell.exec("setprop ${key.shellQuote()} ${value.shellQuote()}")
    }

    /** Returns false when [permit] is not on the device pack permit list. */
    fun settingsPut(
        permit: SettingsPermit,
        value: String,
        permitted: Set<SettingsPermit>,
    ): Boolean {
        if (permit !in permitted) return false
        return shell.exec(
            "settings put ${permit.namespace.shellQuote()} ${permit.key.shellQuote()} ${value.shellQuote()}",
        )
    }

    /** Remove a settings key. Returns false when [permit] is not on the device pack permit list. */
    fun settingsDelete(
        permit: SettingsPermit,
        permitted: Set<SettingsPermit>,
    ): Boolean {
        if (permit !in permitted) return false
        return shell.exec(
            "settings delete ${permit.namespace.shellQuote()} ${permit.key.shellQuote()}",
        )
    }

    /** Android undoes a direct write to `zen_mode`, so Do Not Disturb has a command of its own. */
    fun setDoNotDisturb(on: Boolean): Boolean = shell.exec("cmd notification set_dnd ${if (on) "priority" else "off"}")

    /** Whether Do Not Disturb is on, in any of its modes; null when the read fails. */
    fun readDoNotDisturb(): Boolean? =
        when (val read = readSettings(ZEN_MODE)) {
            is SettingsRead.Value -> read.value != "0"
            SettingsRead.Unset -> false
            SettingsRead.Failed -> null
        }

    /**
     * Read a settings value. Distinguishes a failed privileged read from an unset key:
     * `settings get` prints the literal `null` when the key is unset; a failed PServer read is "".
     */
    fun readSettings(permit: SettingsPermit): SettingsRead {
        // The marker tells a setting stored empty from a read that failed, which prints nothing:
        // a lost transaction, or `settings` itself failing.
        val command = "settings get ${permit.namespace.shellQuote()} ${permit.key.shellQuote()}"
        val raw = shell.read("v=\$($command) && echo \"v=\$v\"").trim()
        if (!raw.startsWith(VALUE_MARKER)) return SettingsRead.Failed
        val value = raw.removePrefix(VALUE_MARKER)
        return if (value.equals("null", ignoreCase = true)) SettingsRead.Unset else SettingsRead.Value(value)
    }

    /**
     * Read a system property. `getprop` prints "" both for an unset property and when the
     * privileged read fails, so the output carries a `v=` marker: "v=" alone is unset, and no
     * marker at all is a failed read.
     */
    fun readSetprop(key: String): SetpropRead {
        val raw = shell.read("echo \"v=\$(getprop ${key.shellQuote()})\"").trim()
        if (!raw.startsWith(VALUE_MARKER)) return SetpropRead.Failed
        val value = raw.removePrefix(VALUE_MARKER)
        return if (value.isEmpty()) SetpropRead.Unset else SetpropRead.Value(value)
    }

    private companion object {
        const val VALUE_MARKER = "v="
        val ZEN_MODE = SettingsPermit("global", "zen_mode")

        // "ResumedActivity: ActivityRecord{e4ec43f u0 com.example.app/.MainActivity t597}"
        val RESUMED_PACKAGE = Regex("""\su\d+\s([A-Za-z][A-Za-z0-9_.]*)/""")
    }
}

/** Result of [PrivilegedHookShell.readSetprop]. */
internal sealed interface SetpropRead {
    data class Value(
        val value: String,
    ) : SetpropRead

    data object Unset : SetpropRead

    data object Failed : SetpropRead
}

/** Result of [PrivilegedHookShell.readSettings]. */
internal sealed interface SettingsRead {
    data class Value(
        val value: String,
    ) : SettingsRead

    data object Unset : SettingsRead

    data object Failed : SettingsRead
}
