package com.odininputmirror.data.fixtures

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySharedPreferencesTest {
    @Test
    fun commitCanFailWithoutWriting() {
        val prefs = MemorySharedPreferences()
        prefs.commitSucceeds = false

        assertFalse(prefs.edit().putString("k", "v").commit())
        assertFalse(prefs.contains("k"))
    }

    @Test
    fun applyWritesAndNotifies() {
        val prefs = MemorySharedPreferences()
        val heard = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> heard += key }
        prefs.registerOnSharedPreferenceChangeListener(listener)

        prefs.edit().putBoolean("on", true).apply()

        assertTrue(prefs.getBoolean("on", false))
        assertEquals(listOf("on"), heard)
    }

    @Test
    fun getStringSetReturnsTheStoredSet() {
        val prefs = MemorySharedPreferences()
        prefs.edit().putStringSet("pads", mutableSetOf("a")).apply()

        assertSame(prefs.values["pads"], prefs.getStringSet("pads", null))
    }
}
