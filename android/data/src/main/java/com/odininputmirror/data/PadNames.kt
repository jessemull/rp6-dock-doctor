package com.odininputmirror.data

import android.content.SharedPreferences
import com.odininputmirror.domain.model.sameStableId
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The names the user gave controllers, by stable id. Only what the app shows changes: a pad is still
 * matched, mirrored and logged by the name it reports.
 */
class PadNames(
    private val prefs: SharedPreferences,
) {
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun all(): Map<String, String> =
        prefs.all.entries
            .mapNotNull { (id, name) -> (name as? String)?.takeIf { it.isNotBlank() }?.let { id to it } }
            .toMap()

    /** Call the pad [stableId] by [name]; an empty one, or the one it reports as [original], undoes that. */
    @Synchronized
    fun set(
        stableId: String,
        name: String,
        original: String = "",
    ) {
        if (stableId.isBlank()) return
        val clean = clean(name).takeIf { it.isNotEmpty() && it != original }
        val known = all()
        if (known.nameOf(stableId) == clean) return
        change {
            known.keys.filter { sameStableId(it, stableId) }.forEach(::remove)
            if (clean != null) putString(stableId, clean)
        }
    }

    @Synchronized
    fun forget(stableIds: Collection<String>) {
        if (stableIds.isNotEmpty()) change { stableIds.forEach(::remove) }
    }

    @Synchronized
    fun clear() = change { clear() }

    private fun change(edit: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(edit).apply()
        notifyChanged()
    }

    /** [listener] runs after every change, on the thread that made it. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** Tells the listeners; also for a change that wrote the file itself. */
    fun notifyChanged() = listeners.forEach { it() }

    companion object {
        const val PREFS = "pad_names"
        const val MAX_LENGTH = 30

        /** [name] on one line, without space around it, and at most [MAX_LENGTH] long. */
        fun clean(name: String): String {
            val line = name.map { if (it.isISOControl() || it in LINE_BREAKS) ' ' else it }.joinToString("").trim()
            val cut = line.take(MAX_LENGTH)
            // Never half of a character written as two.
            return (if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut).trim()
        }

        private const val LINE_BREAKS = "\u2028\u2029"
    }
}

/** The user's name for the pad [stableId] among these, or null. */
fun Map<String, String>.nameOf(stableId: String?): String? = ofPad(stableId)

/** What these hold for the pad [stableId], under any of the ids that name it, or null. */
fun <T> Map<String, T>.ofPad(stableId: String?): T? {
    if (stableId.isNullOrBlank()) return null
    return this[stableId] ?: entries.firstOrNull { sameStableId(it.key, stableId) }?.value
}
