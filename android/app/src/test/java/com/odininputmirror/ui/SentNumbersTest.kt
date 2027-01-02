package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentNumbersTest {
    private var now = 10_000L
    private val sent = SentNumbers { now }

    @Test
    fun onlyTheLastOneSentIsTheNumberNow() {
        listOf(350L, 300L, 350L).forEach(sent::add)
        assertEquals(350, sent.latest(stored = 300))
        assertFalse(sent.isCurrent(350))
        assertFalse(sent.isCurrent(300))
        assertTrue(sent.isCurrent(350))
        assertEquals(900, sent.latest(stored = 900))
    }

    @Test
    fun twoSeenBackAsOneDoNotHideANumberSetLaterElsewhere() {
        sent.add(350)
        sent.add(300)
        now += 6_000
        assertTrue(sent.isCurrent(350))
        assertEquals(350, sent.latest(stored = 350))
    }
}
