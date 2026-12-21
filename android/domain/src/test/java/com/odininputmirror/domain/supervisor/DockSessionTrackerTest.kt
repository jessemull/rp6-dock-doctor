package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.supervisor.DockSessionTracker.Edge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DockSessionTrackerTest {
    private val tracker = DockSessionTracker()

    @Test
    fun `a first observation while docked and on resumes`() {
        assertEquals(Edge.Started(DockSessionStart.Resumed), tracker.observe(docked = true, masterEnabled = true))
    }

    @Test
    fun `a first observation outside a session is no edge`() {
        assertNull(tracker.observe(docked = false, masterEnabled = true))
        assertNull(tracker.observe(docked = false, masterEnabled = true))
    }

    @Test
    fun `docking then undocking with the master on`() {
        tracker.observe(docked = false, masterEnabled = true)

        assertEquals(Edge.Started(DockSessionStart.Docked), tracker.observe(docked = true, masterEnabled = true))
        assertNull(tracker.observe(docked = true, masterEnabled = true))
        assertEquals(Edge.Ended(DockSessionEnd.Undocked), tracker.observe(docked = false, masterEnabled = true))
    }

    @Test
    fun `turning off and on while docked`() {
        tracker.observe(docked = true, masterEnabled = true)

        assertEquals(Edge.Ended(DockSessionEnd.TurnedOff), tracker.observe(docked = true, masterEnabled = false))
        assertEquals(Edge.Started(DockSessionStart.TurnedOn), tracker.observe(docked = true, masterEnabled = true))
    }

    @Test
    fun `docking with the master off is no edge, and undocking while off is none either`() {
        tracker.observe(docked = false, masterEnabled = false)

        assertNull(tracker.observe(docked = true, masterEnabled = false))
        assertNull(tracker.observe(docked = false, masterEnabled = false))
    }

    @Test
    fun `undocking and turning off in one tick counts as undocked`() {
        tracker.observe(docked = true, masterEnabled = true)

        assertEquals(Edge.Ended(DockSessionEnd.Undocked), tracker.observe(docked = false, masterEnabled = false))
    }
}
