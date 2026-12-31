package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.FaceSide
import org.junit.Assert.assertEquals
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

    @Test
    fun faceButtonsAreRememberedPerPadUntilTheyChange() {
        val link =
            FaceLink(
                sides = mapOf(GamepadRole.Y to FaceSide.TOP, GamepadRole.X to FaceSide.LEFT),
                profileOf = mapOf(GamepadRole.Y to GamepadRole.X, GamepadRole.X to GamepadRole.Y),
            )
        assertEquals(FaceLink.NONE, layouts.faces("2dc8:6101"))
        layouts.setFaces("2dc8:6101", link)
        assertEquals(link, PadLayouts(prefs).faces("2dc8:6101"))
        assertEquals(FaceLink.NONE, PadLayouts(prefs).faces("045e:02e0"))

        layouts.setFaces("2dc8:6101", FaceLink.NONE)
        assertEquals(FaceLink.NONE, layouts.faces("2dc8:6101"))

        layouts.setFaces("2dc8:6101", link)
        layouts.clear()
        assertEquals(FaceLink.NONE, layouts.faces("2dc8:6101"))
    }

    @Test
    fun damagedFaceButtonsAreIgnored() {
        listOf("", "y", "y:TOP", "nope:TOP:y", "y:UP:y", "y:TOP:nope").forEach { stored ->
            prefs.edit().putString("faces:2dc8:6101", stored).apply()
            assertEquals(stored, FaceLink.NONE, layouts.faces("2dc8:6101"))
        }
    }
}
