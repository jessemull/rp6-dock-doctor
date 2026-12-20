package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.supervisor.DaemonProtocolGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DaemonProtocolGuardTest {
    private val compatible = DaemonHandshake(compatible = true, supportsRumble = false)
    private val mismatched = DaemonHandshake(compatible = false, supportsRumble = false)

    @Test
    fun aDaemonLeftOverFromAnUpdateGetsOneRelaunch() {
        val guard = DaemonProtocolGuard()
        assertEquals(Verdict.Relaunch, guard.observe(mismatched))
        guard.onRelaunched()
        assertEquals(Verdict.Compatible, guard.observe(null))
        assertEquals(Verdict.Compatible, guard.observe(compatible))
    }

    @Test
    fun aThrottledRelaunchIsAskedForAgainRatherThanHeld() {
        val guard = DaemonProtocolGuard()
        assertEquals(Verdict.Relaunch, guard.observe(mismatched))
        assertEquals(Verdict.Relaunch, guard.observe(mismatched))
    }

    @Test
    fun aBundledDaemonThatStillMismatchesIsHeldNotLooped() {
        val guard = DaemonProtocolGuard()
        assertEquals(Verdict.Relaunch, guard.observe(mismatched))
        guard.onRelaunched()
        assertEquals(Verdict.Compatible, guard.observe(null))
        assertEquals(Verdict.Hold, guard.observe(mismatched))
        assertEquals(Verdict.Hold, guard.observe(null))
        assertEquals(Verdict.Hold, guard.observe(compatible))
        assertTrue(guard.isHolding)
    }

    @Test
    fun aCompatibleDaemonInBetweenEarnsTheNextMismatchAnotherRelaunch() {
        val guard = DaemonProtocolGuard()
        guard.observe(mismatched)
        guard.onRelaunched()
        assertEquals(Verdict.Compatible, guard.observe(compatible))
        assertEquals(Verdict.Relaunch, guard.observe(mismatched))
    }
}
