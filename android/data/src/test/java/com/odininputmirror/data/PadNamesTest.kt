package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadNamesTest {
    private val prefs = MemorySharedPreferences()
    private val names = PadNames(prefs)
    private val pad = "uniq/aa:bb:cc:a1:b2:c3"

    @Test
    fun aNameIsKeptForTheSamePadHoweverItsIdIsWritten() {
        names.set("2022:3001/$pad", "Blue Xbox")
        assertEquals("Blue Xbox", PadNames(prefs).all().nameOf(pad))
        assertNull(names.all().nameOf("uniq/other"))
        assertNull(names.all().nameOf(null))

        names.set(pad, "Red Xbox")
        assertEquals(mapOf(pad to "Red Xbox"), names.all())
    }

    @Test
    fun anEmptyNameOrTheOriginalOneGoesBackToTheOriginal() {
        for (undo in listOf("", "  \n", "Xbox Wireless Controller")) {
            names.set(pad, "Blue Xbox")
            names.set(pad, undo, original = "Xbox Wireless Controller")
            assertTrue(names.all().isEmpty())
        }
    }

    @Test
    fun aNameIsOneTrimmedLineOfAtMostThirtyCharacters() {
        assertEquals("Blue Xbox", PadNames.clean("  Blue\nXbox\r\n"))
        assertEquals("a b", PadNames.clean("a\u2028b"))
        assertEquals("x".repeat(30), PadNames.clean("x".repeat(40)))
        // An emoji takes two chars and is never cut in half.
        assertEquals("x".repeat(29), PadNames.clean("x".repeat(29) + "\uD83C\uDFAE"))
    }

    @Test
    fun listenersHearChangesOnly() {
        var heard = 0
        val listener: () -> Unit = { heard++ }
        names.addListener(listener)
        names.set(pad, "Blue Xbox")
        names.set(pad, "Blue Xbox")
        names.forget(emptyList())
        assertEquals(1, heard)
        names.forget(listOf(pad))
        names.clear()
        assertEquals(3, heard)
        names.removeListener(listener)
        names.set(pad, "Blue Xbox")
        assertEquals(3, heard)
    }
}
