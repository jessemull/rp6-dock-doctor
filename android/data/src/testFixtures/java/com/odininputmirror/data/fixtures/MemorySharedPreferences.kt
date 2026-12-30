package com.odininputmirror.data.fixtures

import android.content.SharedPreferences

/**
 * In-memory [SharedPreferences] that behaves like the platform one: [commit] and [apply] write the
 * same map, a null string or set removes its key, removals in an edit happen before its puts,
 * [getStringSet] hands back the stored set, and listeners hear each change.
 * [values] is that map, for tests that plant raw entries.
 */
class MemorySharedPreferences : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    /** As with a full disk: the edit is kept in memory, and [commit] reports that it was not saved. */
    var commitFails = false
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(
        key: String?,
        defValue: String?,
    ): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(
        key: String?,
        defValues: MutableSet<String>?,
    ): MutableSet<String>? = (values[key] as? MutableSet<String>) ?: defValues

    override fun getInt(
        key: String?,
        defValue: Int,
    ): Int = values[key] as? Int ?: defValue

    override fun getLong(
        key: String?,
        defValue: Long,
    ): Long = values[key] as? Long ?: defValue

    override fun getFloat(
        key: String?,
        defValue: Float,
    ): Float = values[key] as? Float ?: defValue

    override fun getBoolean(
        key: String?,
        defValue: Boolean,
    ): Boolean = values[key] as? Boolean ?: defValue

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        if (listener != null) listeners += listener
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        listeners.remove(listener)
    }

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clear = false

        override fun putString(
            key: String?,
            value: String?,
        ) = apply { if (value == null) removals += key!! else pending[key!!] = value }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?,
        ) = apply { if (values == null) removals += key!! else pending[key!!] = HashSet(values) }

        override fun putInt(
            key: String?,
            value: Int,
        ) = apply { pending[key!!] = value }

        override fun putLong(
            key: String?,
            value: Long,
        ) = apply { pending[key!!] = value }

        override fun putFloat(
            key: String?,
            value: Float,
        ) = apply { pending[key!!] = value }

        override fun putBoolean(
            key: String?,
            value: Boolean,
        ) = apply { pending[key!!] = value }

        override fun remove(key: String?) = apply { removals += key!! }

        override fun clear() = apply { clear = true }

        override fun commit(): Boolean {
            write()
            return !commitFails
        }

        override fun apply() {
            write()
        }

        private fun write() {
            val changed = linkedSetOf<String?>()
            if (clear) {
                changed += values.keys
                values.clear()
            }
            removals.forEach { key ->
                if (values.remove(key) != null || clear) changed += key
            }
            pending.forEach { (key, value) ->
                if (values[key] != value) changed += key
                values[key] = value
            }
            changed.forEach { key ->
                listeners.toList().forEach { it.onSharedPreferenceChanged(this@MemorySharedPreferences, key) }
            }
        }
    }
}
