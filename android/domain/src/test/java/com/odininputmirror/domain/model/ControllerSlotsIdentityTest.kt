package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerSlotsIdentityTest {
    @Test
    fun setSlotClearsMigratedSerialDuplicates() {
        val slots =
            ControllerSlots.setSlot(
                listOf("2022:3001/uniq/aabbccddeeff", "uniq/other", "", ""),
                2,
                "uniq/aabbccddeeff",
            )
        assertEquals(listOf("", "uniq/other", "uniq/aabbccddeeff", ""), slots)
    }

    @Test
    fun sameStableIdMatchesSerialAcrossMigratedForms() {
        assertTrue(sameStableId("2022:3001/uniq/aabbccddeeff", "uniq/aabbccddeeff"))
        assertFalse(sameStableId("uniq/aabbccddeeff", "uniq/other"))
    }

    @Test
    fun bounceAllowlistUsesAssignedSlotsOnly() {
        assertEquals(
            listOf("uniq/aa", "uniq/bb"),
            bounceAllowlistIds(listOf("uniq/aa", "", "uniq/bb", ""), "uniq/manual"),
        )
        assertEquals(
            listOf("uniq/manual"),
            bounceAllowlistIds(ControllerSlots.empty(), "uniq/manual"),
        )
        assertEquals(emptyList<String>(), bounceAllowlistIds(ControllerSlots.empty(), null))
    }
}
