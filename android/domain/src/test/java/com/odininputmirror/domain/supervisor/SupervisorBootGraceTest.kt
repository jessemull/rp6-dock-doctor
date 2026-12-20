package com.odininputmirror.domain.supervisor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupervisorBootGraceTest {
    @Test
    fun defersAutoMirrorWhileElapsedRealtimeIsInsideGrace() {
        assertTrue(SupervisorBootGrace.inGracePeriod(0L))
        assertTrue(SupervisorBootGrace.inGracePeriod(SupervisorBootGrace.MS - 1))
        assertFalse(SupervisorBootGrace.inGracePeriod(SupervisorBootGrace.MS))
    }
}
