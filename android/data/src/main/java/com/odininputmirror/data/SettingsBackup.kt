package com.odininputmirror.data

import android.content.SharedPreferences
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Why a backup cannot be used. Nothing has been changed. */
class BackupException(
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(reason.name, cause) {
    enum class Reason { NotABackup, TooLarge, FromNewerVersion, Damaged, NotSaved }
}

/**
 * The user's settings, button maps, drawings and controller names as one JSON file, and back.
 *
 * A file can come from anywhere, and some settings decide what runs as root: which apps are
 * force-stopped and which system settings are changed. So a restore takes only the keys it knows, each
 * of its own type, and [check] reads the whole file before [restore] writes anything. Apps that Auto-Close
 * would not offer and extras this device does not have are left out rather than refused, as a backup can
 * come from another handheld.
 */
class SettingsBackup internal constructor(
    private val settingsPrefs: SharedPreferences,
    private val layoutPrefs: SharedPreferences,
    private val namePrefs: SharedPreferences,
    private val settings: AndroidMirrorSettingsRepository,
    /** The packages Auto-Close offers now. */
    private val closable: () -> Set<String>,
    private val extras: () -> List<SystemExtraPack>,
) {
    /** A backup that has been read and found good. */
    class Checked internal constructor(
        internal val schema: Int,
        internal val settings: Map<String, Any>,
        internal val layouts: Map<String, Any>,
        internal val names: Map<String, String>,
        /** Some apps or extras in it are not on this device, and were left out. */
        val leftOut: Boolean,
    )

    fun export(): String {
        // Brings the file up to this version first.
        if (!settings.isSchemaSupported()) refuse(BackupException.Reason.FromNewerVersion)
        val stored = settingsPrefs.all
        val profiles =
            stored.filter { (key, value) ->
                key.startsWith(KEY_PROFILE_PREFIX) && value is String && readableProfile(value)
            }
        return JSONObject()
            .put(APP, APP_NAME)
            .put(FORMAT, FORMAT_VERSION)
            .put(SCHEMA, AndroidMirrorSettingsRepository.SCHEMA_VERSION)
            .put(SETTINGS, (stored.filterKeys { it in KEYS } + profiles).toJson())
            .put(LAYOUTS, layoutPrefs.all.toJson())
            .put(NAMES, namePrefs.all.toJson())
            .toString(2)
    }

    /** Reads [text]; throws [BackupException] when any of it is not as [export] writes it. */
    fun check(text: String): Checked {
        if (text.toByteArray().size > MAX_BYTES) refuse(BackupException.Reason.TooLarge)
        val root = parse(text)
        val format = root.opt(FORMAT) as? Int ?: damaged()
        val schema = root.opt(SCHEMA) as? Int ?: damaged()
        if (format > FORMAT_VERSION || schema > AndroidMirrorSettingsRepository.SCHEMA_VERSION) {
            refuse(BackupException.Reason.FromNewerVersion)
        }
        if (format < 1 || schema < 0) damaged()
        val stored = checkedSettings(root.section(SETTINGS))
        val apps = onlyClosable(stored)
        val offered = onlyOffered(stored)
        return Checked(
            schema = schema,
            settings = stored + apps.kept + offered.kept,
            layouts = checkedLayouts(root.section(LAYOUTS)),
            names = checkedNames(root.section(NAMES)),
            leftOut = apps.leftOut || offered.leftOut,
        )
    }

    /** Replaces everything a backup holds. Call with the daemon lock held; the master switch stays as it is. */
    fun restore(backup: Checked) {
        val before = listOf(settingsPrefs, layoutPrefs, namePrefs).associateWith { HashMap(it.all) }
        val saved =
            settings.restore(backup.schema, backup.settings) &&
                layoutPrefs.replaceWith(backup.layouts) &&
                namePrefs.replaceWith(backup.names)
        if (saved) return
        // All or nothing: a failed write still shows in the values Android keeps in memory.
        before.forEach { (prefs, values) -> prefs.replaceWith(values) }
        refuse(BackupException.Reason.NotSaved)
    }

    private fun checkedSettings(stored: Map<String, Any>): Map<String, Any> {
        val known = mutableMapOf<String, Any>()
        for ((key, value) in stored) {
            if (key.startsWith(KEY_PROFILE_PREFIX)) {
                known[key] = checkedProfile(key, value)
            } else {
                // A key this version does not know is not written.
                known[key] = (KEYS[key] ?: continue).read(value) ?: damaged()
            }
        }
        (known[KEY_DOCK_CONTROLLER] as String?)?.let { choice ->
            if (DockController.entries.none { it.name == choice }) damaged()
        }
        for (key in listOf(KEY_CONTROLLER_SLOT_IDS, KEY_CONTROLLER_SLOT_NAMES)) {
            if (known.lines(key).size > ControllerSlots.COUNT) damaged()
        }
        return known + onePadPerSlot(known)
    }

    /** A controller plays once: a second slot with the same one is left empty, as the app itself does. */
    private fun onePadPerSlot(known: Map<String, Any>): Map<String, Any> {
        val ids = known.lines(KEY_CONTROLLER_SLOT_IDS)
        val repeated = ids.indices.filter { slot -> ids.take(slot).any { sameStableId(it, ids[slot]) } }
        if (repeated.isEmpty()) return emptyMap()
        return listOf(KEY_CONTROLLER_SLOT_IDS, KEY_CONTROLLER_SLOT_NAMES).filter { it in known }.associateWith { key ->
            known.lines(key).mapIndexed { slot, text -> if (slot in repeated) "" else text }.joinToString("\n")
        }
    }

    private fun checkedProfile(
        key: String,
        value: Any,
    ): String {
        if (value !is String || !readableProfile(value) || !isPlain(key)) damaged()
        // Written again from what was understood, so nothing else in it is kept.
        return ProfileCodec.encode(ProfileCodec.decode(value))
    }

    /** The app force-stops these as root. */
    private fun onlyClosable(known: Map<String, Any>): Filtered {
        val keys = listOf(KEY_HOOK_PACKAGE_NAMES, KEY_AUTO_CLOSE_APP_NAMES).filter { it in known }
        if (keys.isEmpty()) return Filtered(emptyMap(), leftOut = false)
        val allowed = closable()
        return Filtered(
            kept = keys.associateWith { key -> known.lines(key).filter { it in allowed }.joinToString("\n") },
            leftOut = keys.any { key -> known.lines(key).any { it.isNotBlank() && it !in allowed } },
        )
    }

    /** Extras, options and numbers this device's pack has. */
    private fun onlyOffered(known: Map<String, Any>): Filtered {
        val offered = extras().associateBy { it.id }
        val enabled = known.lines(KEY_ENABLED_SYSTEM_EXTRA_IDS).filter { it.isNotBlank() }
        val chosen = known.pairs(KEY_SYSTEM_EXTRA_CHOICES)
        val numbered = known.pairs(KEY_SYSTEM_EXTRA_NUMBERS)
        val picked =
            chosen.filter { (id, option) ->
                offered[id]?.options.orEmpty().any { it.id == option }
            }
        val choices =
            picked.filter { (id, option) ->
                offered
                    .getValue(id)
                    .options
                    .first { it.id == option }
                    .isOffered(picked)
            }
        val numbers =
            numbered.filter { (id, text) ->
                val number = text.toIntOrNull()
                number != null &&
                    offered[id]
                        ?.options
                        .orEmpty()
                        .mapNotNull { it.number }
                        .any { number in it.min..it.max }
            }
        val cleaned =
            mapOf(
                KEY_ENABLED_SYSTEM_EXTRA_IDS to
                    enabled.filter { it in offered }.joinToString("\n"),
                KEY_SYSTEM_EXTRA_CHOICES to choices.entries.joinToString("\n") { "${it.key}=${it.value}" },
                KEY_SYSTEM_EXTRA_NUMBERS to numbers.entries.joinToString("\n") { "${it.key}=${it.value}" },
            )
        return Filtered(
            kept = cleaned.filterKeys { it in known },
            // An option held back by another choice is on this device, so it does not count.
            leftOut =
                enabled.any { it !in offered } || picked.size < chosen.size || numbers.size < numbered.size,
        )
    }

    private fun checkedLayouts(stored: Map<String, Any>): Map<String, Any> =
        stored.filterKeys(PadLayouts::isKey).mapValues { (key, value) ->
            val type = if (key == PadLayouts.KEY_SYMMETRIC) Type.Texts else Type.Line
            type.read(value).takeIf { isPlain(key) } ?: damaged()
        }

    private fun checkedNames(stored: Map<String, Any>): Map<String, String> =
        stored
            .mapValues { (id, name) ->
                if (name !is String || id.isBlank() || !isPlain(id)) damaged()
                PadNames.clean(name)
            }.filterValues { it.isNotEmpty() }

    /** What a setting holds. [read] gives the value to store, or null when it is not of this type. */
    private enum class Type {
        Flag {
            override fun read(value: Any) = value as? Boolean
        },
        Number {
            override fun read(value: Any) =
                if (value is Int ||
                    value is Long
                ) {
                    (value as kotlin.Number).toLong()
                } else {
                    null
                }
        },
        Line {
            override fun read(value: Any) = (value as? String)?.takeIf(::isPlain)
        },
        Lines {
            override fun read(value: Any) = (value as? String)?.takeIf { text -> text.split('\n').all(::isPlain) }
        },
        Texts {
            override fun read(value: Any): Set<String>? {
                val array = value as? JSONArray ?: return null
                val texts = List(array.length()) { array.opt(it) as? String ?: return null }
                return texts.toSet().takeIf { it.all(::isPlain) }
            }
        }, ;

        abstract fun read(value: Any): Any?
    }

    private class Filtered(
        val kept: Map<String, Any>,
        val leftOut: Boolean,
    )

    companion object {
        /** Far more than any real backup holds. */
        const val MAX_BYTES = 1_000_000

        /** Whether [text] is a backup of this app, of any version. [check] says if it can be restored. */
        internal fun isBackup(text: String): Boolean =
            try {
                parse(text)
                true
            } catch (_: BackupException) {
                false
            }

        private fun parse(text: String): JSONObject {
            val root =
                try {
                    JSONObject(text)
                } catch (error: JSONException) {
                    refuse(BackupException.Reason.NotABackup, error)
                } catch (error: StackOverflowError) {
                    // The parser calls itself for each level of a file nested thousands deep.
                    refuse(BackupException.Reason.NotABackup, error)
                }
            if (root.opt(APP) != APP_NAME) refuse(BackupException.Reason.NotABackup)
            return root
        }

        private const val FORMAT_VERSION = 1
        private const val APP = "app"
        internal const val APP_NAME = "rp6-dock-doctor"
        private const val FORMAT = "format"
        private const val SCHEMA = "schema"
        private const val SETTINGS = "settings"
        private const val LAYOUTS = "pad_layouts"
        private const val NAMES = "pad_names"

        /**
         * The settings a backup holds. Left out are the master switch and whether setup was done, which
         * stay as they are, and the config generation, which belongs to the running daemon.
         */
        private val KEYS =
            mapOf(
                KEY_HOME_AS_BACK to Type.Flag,
                KEY_SELECT_R1_HOME to Type.Flag,
                KEY_SELECT_R1_CLOSE to Type.Flag,
                KEY_VIRTUAL_MOUSE to Type.Flag,
                KEY_SELECT_L1_BACK to Type.Flag,
                KEY_BLUETOOTH_RECONNECT to Type.Flag,
                KEY_SYSTEM_EXTRAS_ENABLED to Type.Flag,
                KEY_CONNECT_DEBOUNCE_MS to Type.Number,
                KEY_DISCONNECT_DEBOUNCE_MS to Type.Number,
                KEY_DOCK_CONTROLLER to Type.Line,
                KEY_MANUAL_INTERNAL_GUID to Type.Line,
                KEY_MANUAL_INTERNAL_ID to Type.Line,
                KEY_MANUAL_EXTERNAL_GUID to Type.Line,
                KEY_MANUAL_EXTERNAL_NAME to Type.Line,
                KEY_MANUAL_EXTERNAL_ID to Type.Line,
                KEY_FAVORITE_EXTERNAL_NAME to Type.Line,
                KEY_CONTROLLER_SLOT_IDS to Type.Lines,
                KEY_CONTROLLER_SLOT_NAMES to Type.Lines,
                KEY_HOOK_PACKAGE_NAMES to Type.Lines,
                KEY_AUTO_CLOSE_APP_NAMES to Type.Lines,
                KEY_ENABLED_SYSTEM_EXTRA_IDS to Type.Lines,
                KEY_SYSTEM_EXTRA_CHOICES to Type.Lines,
                KEY_SYSTEM_EXTRA_NUMBERS to Type.Lines,
                // Only an older schema has these, and its migrations read them.
                LEGACY_KEY_FAVORITE_EXTERNAL_ID to Type.Line,
                LEGACY_KEY_PAD_PRIORITY_IDS to Type.Lines,
                LEGACY_KEY_AUTO_MIRROR_ENABLED to Type.Flag,
                LEGACY_KEY_MANUAL_MODE_OVERRIDE to Type.Line,
            )
    }
}

private const val MAX_LINE = 1_000

private fun isPlain(text: String) = text.length <= MAX_LINE && text.none { it.isISOControl() }

private fun damaged(): Nothing = refuse(BackupException.Reason.Damaged)

private fun refuse(
    reason: BackupException.Reason,
    cause: Throwable? = null,
): Nothing = throw BackupException(reason, cause)

private fun readableProfile(text: String) = ProfileCodec.isCurrent(text)

private fun Map<String, Any>.lines(key: String): List<String> = (this[key] as String?)?.split('\n').orEmpty()

private fun Map<String, Any>.pairs(key: String): Map<String, String> =
    lines(key).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

private fun JSONObject.section(name: String): Map<String, Any> {
    val section = opt(name) as? JSONObject ?: damaged()
    return section.keys().asSequence().associateWith { section.get(it) }
}

private fun Map<String, *>.toJson() =
    JSONObject().also { json ->
        for ((key, value) in this) json.put(key, if (value is Set<*>) JSONArray(value) else value)
    }

internal fun SharedPreferences.Editor.putAny(
    key: String,
    value: Any,
) {
    when (value) {
        is Boolean -> putBoolean(key, value)
        is Int -> putInt(key, value)
        is Long -> putLong(key, value)
        is String -> putString(key, value)
        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
    }
}

private fun SharedPreferences.replaceWith(values: Map<String, Any?>): Boolean {
    val edit = edit().clear()
    for ((key, value) in values) edit.putAny(key, value ?: continue)
    return edit.commit()
}
