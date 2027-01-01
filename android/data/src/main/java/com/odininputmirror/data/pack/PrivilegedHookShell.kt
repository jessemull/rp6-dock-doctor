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

    /**
     * Make every change in [writes] with one command, in order. Returns false, and runs nothing, when
     * one of them is not in [permitted]; otherwise whether the command was delivered.
     */
    fun write(
        writes: List<DeviceWrite>,
        permitted: Set<DeviceKey>,
    ): Boolean {
        if (writes.any { it.target !in permitted }) return false
        return shell.exec(writes.joinToString("; ", transform = ::writeCommand))
    }

    private fun writeCommand(write: DeviceWrite): String =
        when (write) {
            is DeviceWrite.Setprop -> "setprop ${write.key.shellQuote()} ${write.value.shellQuote()}"
            is DeviceWrite.Settings -> "settings put ${write.permit.quoted()} ${write.value.shellQuote()}"
            is DeviceWrite.DeleteSetting -> "settings delete ${write.permit.quoted()}"
        }

    /**
     * Read every key with one command. One that could not be read is asked for once more on its own, so
     * a key that fails does not cost the others theirs.
     */
    fun readAll(keys: Set<DeviceKey>): Map<DeviceKey, KeyRead> {
        if (keys.isEmpty()) return emptyMap()
        val first = if (keys.size == 1) keys.associateWith(::read) else readTogether(keys.toList())
        return first.mapValues { (key, read) -> if (read == KeyRead.Failed) read(key) else read }
    }

    fun read(key: DeviceKey): KeyRead = parse(key, shell.read(readCommand(key)))

    // A marker line before each answer and after the last. An answer without both of its markers was
    // cut short, and counts as failed.
    private fun readTogether(keys: List<DeviceKey>): Map<DeviceKey, KeyRead> {
        val parts = keys.mapIndexed { i, key -> "echo '${marker(i)}'; ${readCommand(key)}" }
        val lines = shell.read((parts + "echo '${marker(keys.size)}'").joinToString("; ")).lines()
        return keys
            .mapIndexed { i, key ->
                val start = lines.indexOf(marker(i))
                val end = lines.indexOf(marker(i + 1))
                val answer = if (start in 0 until end) lines.subList(start + 1, end).joinToString("\n") else ""
                key to parse(key, answer)
            }.toMap()
    }

    private fun marker(index: Int) = "=read $index="

    // Each answer starts with a `v=` marker, which tells an empty value from a read that failed and
    // printed nothing: a lost transaction, or `settings` itself failing.
    private fun readCommand(key: DeviceKey): String =
        when (key) {
            is DeviceKey.Prop -> "echo \"v=\$(getprop ${key.name.shellQuote()})\""
            is DeviceKey.Setting -> "v=\$(settings get ${key.permit.quoted()}) && echo \"v=\$v\""
        }

    private fun parse(
        key: DeviceKey,
        output: String,
    ): KeyRead {
        val raw = output.trim()
        if (!raw.startsWith(VALUE_MARKER)) return KeyRead.Failed
        val value = raw.removePrefix(VALUE_MARKER)
        val unset =
            when (key) {
                is DeviceKey.Prop -> value.isEmpty()
                // What `settings get` prints for a key that is not set.
                is DeviceKey.Setting -> value.equals("null", ignoreCase = true)
            }
        return if (unset) KeyRead.Unset else KeyRead.Value(value)
    }

    private fun SettingsPermit.quoted() = "${namespace.shellQuote()} ${key.shellQuote()}"

    private companion object {
        const val VALUE_MARKER = "v="

        // "ResumedActivity: ActivityRecord{e4ec43f u0 com.example.app/.MainActivity t597}"
        val RESUMED_PACKAGE = Regex("""\su\d+\s([A-Za-z][A-Za-z0-9_.]*)/""")
    }
}
