package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PressTrackerTest {
    private fun key(
        code: Int,
        down: Boolean,
    ) = CaptureResult.Press(axis = false, code, 0, down)

    private fun axis(
        code: Int,
        sign: Int,
        down: Boolean,
    ) = CaptureResult.Press(axis = true, code, sign, down)

    @Test
    fun aPressCountsWhenLetGo() {
        val tracker = PressTracker()
        assertNull(tracker.feed(key(0x130, true), 0))
        assertEquals(PressVerdict.Commit(CaptureResult.Button(0x130)), tracker.feed(key(0x130, false), 100))
    }

    @Test
    fun theFirstControlOfAGestureIsTheOneMapped() {
        val tracker = PressTracker()
        tracker.feed(axis(0x0a, 1, true), 0)
        tracker.feed(key(0x138, true), 10)
        assertNull(tracker.feed(key(0x138, false), 200))
        assertEquals(PressVerdict.Commit(CaptureResult.AxisButton(0x0a, 1)), tracker.feed(axis(0x0a, 1, false), 210))
    }

    @Test
    fun aHoldRepeatsFasterAfterTheFirstFewAndMapsNothing() {
        val tracker = PressTracker()
        tracker.feed(key(0x130, true), 0)
        assertNull(tracker.tick(749))
        assertEquals(PressVerdict.Hold(key(0x130, true), 1), tracker.tick(750))
        assertNull(tracker.tick(1_149))
        assertEquals(PressVerdict.Hold(key(0x130, true), 2), tracker.tick(1_150))
        assertEquals(PressVerdict.Hold(key(0x130, true), 3), tracker.tick(1_550))
        assertEquals(PressVerdict.Hold(key(0x130, true), 4), tracker.tick(1_750))
        assertEquals(4, tracker.holdCount)
        assertNull(tracker.feed(key(0x130, false), 1_800))
        assertNull(tracker.tick(5_000))
    }

    @Test
    fun lettingGoOfTheFirstControlStopsItsHoldWhileAnotherStaysDown() {
        val tracker = PressTracker()
        tracker.feed(key(0x136, true), 0)
        tracker.feed(key(0x130, true), 100)
        assertEquals(PressVerdict.Hold(key(0x136, true), 1), tracker.tick(750))
        tracker.feed(key(0x136, false), 800)

        assertNull(tracker.tick(5_000))
        assertFalse(tracker.holding(5_000))
        assertNull(tracker.holdingControl)
        assertNull(tracker.feed(key(0x130, false), 5_100))
    }

    @Test
    fun theHoldShowsOnlyOnceItOutlastsAPress() {
        val tracker = PressTracker()
        tracker.feed(key(0x130, true), 0)
        assertFalse(tracker.holding(299))
        assertTrue(tracker.holding(300))
        assertEquals(450L, tracker.untilNextHold(300))
        assertEquals(CaptureResult.Button(0x130), tracker.holdingControl)
        tracker.feed(key(0x130, false), 400)
        assertFalse(tracker.holding(500))
        assertNull(tracker.holdingControl)
    }

    @Test
    fun aLetGoWithNoPressIsIgnored() {
        val tracker = PressTracker()
        assertNull(tracker.feed(key(0x130, false), 0))
        assertNull(tracker.tick(5_000))
    }
}
