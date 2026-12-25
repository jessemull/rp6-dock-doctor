package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadLayoutsTest {
    private val prefs = MemorySharedPreferences()
    private val layouts = PadLayouts(prefs)

    @Test
    fun aPadIsOffsetUntilSwitched() {
        assertFalse(layouts.isSymmetric("2dc8:6101"))
    }

    @Test
    fun theChoiceIsRememberedPerPad() {
        layouts.setSymmetric("2dc8:6101", true)
        assertTrue(PadLayouts(prefs).isSymmetric("2dc8:6101"))
        assertFalse(PadLayouts(prefs).isSymmetric("045e:02e0"))
        layouts.setSymmetric("2dc8:6101", false)
        assertFalse(PadLayouts(prefs).isSymmetric("2dc8:6101"))
    }

    @Test
    fun clearForgetsEveryChoice() {
        layouts.setSymmetric("2dc8:6101", true)
        layouts.clear()
        assertFalse(layouts.isSymmetric("2dc8:6101"))
    }
}
