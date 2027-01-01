package com.odininputmirror.protocol

/** The restore-plan format `input_mirror --keeper` reads. */
const val RESTORE_PLAN_FORMAT = 1

/**
 * The dock extras the keeper puts back if the app's data disappears while they are applied.
 *
 * One line per value, tab-separated, under a `rp6dd-restore FORMAT` header. A header alone means
 * nothing is pending. The daemon rejects the whole plan on any line it does not accept, so only
 * entries that pass [RestoreEntry.isValid] are written; the rest are left to the app's own restore.
 */
data class RestorePlan(
    val entries: List<RestoreEntry>,
) {
    /** Entries past the daemon's [MAX_ENTRIES], which [encode] leaves out. */
    val overCap: List<RestoreEntry> get() = entries.filter { it.isValid }.drop(MAX_ENTRIES)

    fun encode(): String =
        buildString {
            append("rp6dd-restore ").append(RESTORE_PLAN_FORMAT).append('\n')
            entries.filter { it.isValid }.take(MAX_ENTRIES).forEach { append(it.line).append('\n') }
        }

    companion object {
        const val MAX_ENTRIES = 16
    }
}

sealed interface RestoreEntry {
    val line: String
    val isValid: Boolean

    data class Setprop(
        val key: String,
        val value: String,
    ) : RestoreEntry {
        override val line get() = "setprop\t$key\t$value"
        override val isValid get() = validKey(key) && validValue(value)
    }

    data class SettingsPut(
        val namespace: String,
        val key: String,
        val value: String,
    ) : RestoreEntry {
        override val line get() = "settings\t$namespace\t$key\t$value"
        override val isValid get() = validNamespace(namespace) && validKey(key) && validValue(value)
    }

    data class SettingsDelete(
        val namespace: String,
        val key: String,
    ) : RestoreEntry {
        override val line get() = "settings-delete\t$namespace\t$key"
        override val isValid get() = validNamespace(namespace) && validKey(key)
    }

    data object DoNotDisturbOff : RestoreEntry {
        override val line get() = "dnd\toff"
        override val isValid get() = true
    }
}

private const val MAX_KEY = 96
private const val MAX_VALUE = 256
private val KEY = Regex("[A-Za-z0-9_][A-Za-z0-9._-]*")
private val NAMESPACES = setOf("system", "secure", "global")

private fun validKey(key: String) = key.length <= MAX_KEY && KEY.matches(key)

private fun validValue(value: String) = value.length <= MAX_VALUE && value.all { it in ' '..'~' }

private fun validNamespace(namespace: String) = namespace in NAMESPACES
