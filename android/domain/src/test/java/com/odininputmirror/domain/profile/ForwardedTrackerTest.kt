package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardedTrackerTest {
    private val tracker = ForwardedTracker(mappingSlots(odinFallbackTraits()))

    @Test
    fun buttonLightsWhileHeld() {
        tracker.feed(EV_KEY, 0x130, 1)
        assertEquals(setOf(SlotIcon.A), tracker.lit())
        tracker.feed(EV_KEY, 0x130, 0)
        assertTrue(tracker.lit().isEmpty())
    }

    @Test
    fun hatLightsItsDirection() {
        tracker.feed(EV_ABS, 0x11, -1)
        assertEquals(setOf(SlotIcon.DPAD_UP), tracker.lit())
        tracker.feed(EV_ABS, 0x11, 0)
        assertTrue(tracker.lit().isEmpty())
    }

    @Test
    fun stickLightsPastAThirdOfTheTravelSeen() {
        tracker.feed(EV_ABS, 0x00, 128) // rest, first seen
        tracker.feed(EV_ABS, 0x00, 255) // full right
        assertEquals(setOf(SlotIcon.LEFT_STICK_RIGHT), tracker.lit())
        tracker.feed(EV_ABS, 0x00, 0) // full left
        assertEquals(setOf(SlotIcon.LEFT_STICK_LEFT), tracker.lit())
        tracker.feed(EV_ABS, 0x00, 130) // back near rest
        assertTrue(tracker.lit().isEmpty())
    }

    @Test
    fun digitalTriggerLightsWhenItsFirstEventIsAFullPress() {
        // An 8BitDo N30 Pro 2's L2 as it reached the Retroid's pad: 0 to full in one event, and no
        // resting value before it. Taken as rest, that first value kept the trigger dark forever.
        tracker.feed(EV_ABS, ABS_BRAKE, 0x7fff)
        assertEquals(setOf(SlotIcon.LEFT_TRIGGER), tracker.lit())
        tracker.feed(EV_ABS, ABS_BRAKE, 0)
        assertTrue(tracker.lit().isEmpty())
        tracker.feed(EV_ABS, ABS_BRAKE, 0x7fff)
        assertEquals(setOf(SlotIcon.LEFT_TRIGGER), tracker.lit())
    }

    @Test
    fun analogTriggerLightsPastAThirdOfItsTravel() {
        tracker.feed(EV_ABS, ABS_GAS, 0)
        tracker.feed(EV_ABS, ABS_GAS, 255)
        tracker.feed(EV_ABS, ABS_GAS, 60)
        assertTrue(tracker.lit().isEmpty())
        tracker.feed(EV_ABS, ABS_GAS, 120)
        assertEquals(setOf(SlotIcon.RIGHT_TRIGGER), tracker.lit())
    }

    @Test
    fun triggerThatRestsBelowZeroStaysDarkAtRest() {
        tracker.feed(EV_ABS, ABS_GAS, 32767)
        tracker.feed(EV_ABS, ABS_GAS, -32768)
        assertTrue(tracker.lit().isEmpty())
        tracker.feed(EV_ABS, ABS_GAS, 32767)
        assertEquals(setOf(SlotIcon.RIGHT_TRIGGER), tracker.lit())
    }

    private companion object {
        const val ABS_GAS = 0x09
        const val ABS_BRAKE = 0x0a
        const val EV_KEY = 1
        const val EV_ABS = 3
    }
}
