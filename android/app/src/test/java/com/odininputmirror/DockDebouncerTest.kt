package com.odininputmirror

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockDebouncerTest {
    private val debouncer = DockDebouncer()

    private fun verdict(
        docked: Boolean,
        nowMs: Long,
    ) = debouncer.verdict(docked, nowMs, connectDelayMs = 300L, disconnectDelayMs = 750L)

    @Test
    fun theFirstReadingIsTakenAtOnce() {
        assertTrue(verdict(true, 0L))
    }

    @Test
    fun aLinkThatReturnsWithinTheDelayNeverChangesTheVerdict() {
        verdict(true, 0L)
        debouncer.observe(false, 1_000L)
        assertTrue(verdict(false, 1_100L))
        debouncer.observe(true, 1_200L)
        assertTrue(verdict(true, 5_000L))
        // The next drop starts its own delay.
        assertTrue(verdict(false, 6_000L))
    }

    @Test
    fun eachDirectionWaitsItsOwnDelayFromWhenTheChangeBegan() {
        verdict(true, 0L)
        debouncer.observe(false, 1_000L)
        assertTrue(verdict(false, 1_749L))
        assertFalse(verdict(false, 1_750L))
        debouncer.observe(true, 2_000L)
        assertFalse(verdict(true, 2_299L))
        assertTrue(verdict(true, 2_300L))
    }
}
