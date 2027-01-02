package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HeldScrollTest {
    private val scroll = HeldScroll(deadZone = 0.25f)

    @Test
    fun anotherControllersIdleStickDoesNotEndAHeldScroll() {
        scroll.moved(7, 0.8f)
        scroll.moved(8, 0.1f)
        assertEquals(0.8f, scroll.y)
        scroll.moved(7, 0.1f)
        assertEquals(0f, scroll.y)
    }

    @Test
    fun theNewestPushWinsAndOnlyItEndsIt() {
        scroll.moved(7, 0.8f)
        scroll.moved(8, -1f)
        scroll.moved(7, 0f)
        assertEquals(-1f, scroll.y)
        scroll.moved(8, 0f)
        assertEquals(0f, scroll.y)
    }
}
