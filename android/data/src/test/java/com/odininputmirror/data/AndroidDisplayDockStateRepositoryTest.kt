package com.odininputmirror.data

import android.view.Display
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidDisplayDockStateRepositoryTest {
    @Test
    fun onlyAnExternalDisplayThatIsNotOffCountsAsDocked() {
        assertTrue(isExternalDisplayOn(2, Display.STATE_ON))
        assertTrue(isExternalDisplayOn(2, Display.STATE_UNKNOWN))
        assertFalse(isExternalDisplayOn(2, Display.STATE_OFF))
        assertFalse(isExternalDisplayOn(Display.DEFAULT_DISPLAY, Display.STATE_ON))
    }

    private var awake = true
    private var now = 0L
    private val verdict = DockVerdict({ awake }, { now })

    @Test
    fun sleepingWhileDockedStaysDocked() {
        assertTrue(verdict.read(lit = true, attached = true))
        awake = false
        assertTrue(verdict.read(lit = false, attached = true))
        now += 3_600_000
        assertTrue(verdict.read(lit = false, attached = true))
    }

    @Test
    fun unpluggingWhileAsleepUndocks() {
        verdict.read(lit = true, attached = true)
        awake = false
        assertFalse(verdict.read(lit = false, attached = false))
        assertFalse(verdict.read(lit = false, attached = true))
    }

    @Test
    fun aDarkDisplayGetsAMomentToLightUpAfterWaking() {
        verdict.read(lit = true, attached = true)
        awake = false
        verdict.read(lit = false, attached = true)
        awake = true
        now += 3_600_000
        assertTrue(verdict.read(lit = false, attached = true))
        now += DockVerdict.WAKE_GRACE_MS - 1
        assertTrue(verdict.read(lit = false, attached = true))
        now += 1
        assertFalse(verdict.read(lit = false, attached = true))
    }

    @Test
    fun aDisplaySwitchedOffWhileAwakeUndocksAtOnce() {
        verdict.read(lit = true, attached = true)
        assertFalse(verdict.read(lit = false, attached = true))
    }

    @Test
    fun sleepingUndockedStaysUndocked() {
        awake = false
        assertFalse(verdict.read(lit = false, attached = true))
    }
}
