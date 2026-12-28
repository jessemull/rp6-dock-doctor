package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerSlotsTest {
    @Test
    fun migrateFavoriteAndPriority() {
        assertEquals(
            listOf("fav", "p2", "p3", ""),
            ControllerSlots.migrateFromLegacy("fav", listOf("p2", "p3")),
        )
    }

    @Test
    fun migrateSkipsDuplicateFavoriteInPriority() {
        assertEquals(
            listOf("fav", "p2", "", ""),
            ControllerSlots.migrateFromLegacy("fav", listOf("fav", "p2")),
        )
    }

    @Test
    fun emptyLegacyStaysEmpty() {
        assertFalse(ControllerSlots.isConfigured(ControllerSlots.migrateFromLegacy(null, emptyList())))
    }

    @Test
    fun setSlotClearsDuplicates() {
        val slots = ControllerSlots.setSlot(listOf("a", "b", "c", ""), 2, "a")
        assertEquals(listOf("", "b", "a", ""), slots)
    }

    @Test
    fun moveSwaps() {
        assertEquals(listOf("b", "a", "", ""), ControllerSlots.move(listOf("a", "b", "", ""), 0, 1))
        assertNull(ControllerSlots.move(listOf("a", "b", "", ""), 0, -1))
    }

    @Test
    fun decodeBlankAndShortStrings() {
        assertEquals(listOf("", "", "", ""), ControllerSlots.decode(""))
        assertEquals(listOf("a", "", "", ""), ControllerSlots.decode("a"))
        assertEquals(ControllerSlots.empty(), ControllerSlots.decode(null))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val slots = listOf("p1", "", "p3", "p4")
        assertEquals(slots, ControllerSlots.decode(ControllerSlots.encode(slots)))
        assertTrue(ControllerSlots.isConfigured(slots))
        assertEquals("p1", ControllerSlots.playerOneId(slots))
    }

    @Test
    fun setSlotNameStoresLabelAndClearsVacated() {
        val (ids, names) =
            ControllerSlots.setSlotName(
                listOf("a", "b", "", ""),
                listOf("Alpha", "Bravo", "", ""),
                2,
                "a",
                "Alpha",
            )!!
        assertEquals(listOf("", "b", "a", ""), ids)
        assertEquals(listOf("", "Bravo", "Alpha", ""), names)
    }

    @Test
    fun alignNamesFollowsMovedIds() {
        assertEquals(
            listOf("Bravo", "Alpha", "", ""),
            ControllerSlots.alignNames(
                oldIds = listOf("a", "b", "", ""),
                oldNames = listOf("Alpha", "Bravo", "", ""),
                newIds = listOf("b", "a", "", ""),
            ),
        )
    }
}
