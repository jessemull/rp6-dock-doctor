package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PadPriorityTest {
    @Test
    fun emptySavedUsesConnectedOrder() {
        assertEquals(
            listOf("a", "b"),
            PadPriority.mergeIds(emptyList(), listOf("a", "b")),
        )
    }

    @Test
    fun appendsConnectedPadsMissingFromSaved() {
        assertEquals(
            listOf("saved", "new"),
            PadPriority.mergeIds(listOf("saved"), listOf("new", "saved")),
        )
    }

    @Test
    fun moveSwapsNeighbors() {
        assertEquals(listOf("b", "a", "c"), PadPriority.move(listOf("a", "b", "c"), "a", 1))
        assertEquals(listOf("a", "c", "b"), PadPriority.move(listOf("a", "b", "c"), "c", -1))
    }

    @Test
    fun moveRejectsMissingOrOutOfBounds() {
        assertNull(PadPriority.move(listOf("a", "b"), "z", 1))
        assertNull(PadPriority.move(listOf("a", "b"), "a", -1))
        assertNull(PadPriority.move(listOf("a", "b"), "b", 1))
    }
}
