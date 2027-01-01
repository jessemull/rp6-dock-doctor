package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Joined
import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Left
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadAnnouncerTest {
    private val announcer = PadAnnouncer()
    private val blue = PadPlayer("uniq/aa", 1, "Blue Xbox")
    private val couch = PadPlayer("uniq/bb", 2, "Couch Pad")

    private fun see(
        nowMs: Long,
        vararg players: PadPlayer,
        idle: List<String> = emptyList(),
    ) = announcer.observe(nowMs, players.map { it.stableId } + idle, players.toList())

    @Test
    fun `the controllers there at the start are not announced`() {
        assertEquals(emptyList<Any>(), see(0, blue, couch))
        assertEquals(emptyList<Any>(), see(1, blue, couch))
    }

    @Test
    fun `a controller that joins is announced once with its player`() {
        see(0, blue)

        assertEquals(listOf(Joined("Couch Pad", 2)), see(1, blue, couch))
        assertEquals(emptyList<Any>(), see(2, blue, couch))
    }

    @Test
    fun `a controller is gone after two seconds and not before`() {
        see(0, blue, couch)

        assertEquals(emptyList<Any>(), see(1_000, blue))
        assertEquals(2_000L, announcer.nextCheckMs(1_000))
        assertEquals(emptyList<Any>(), see(2_999, blue))
        assertEquals(listOf(Left("Couch Pad")), see(3_000, blue))
        assertNull(announcer.nextCheckMs(3_000))
        assertEquals(listOf(Joined("Couch Pad", 2)), see(9_000, blue, couch))
    }

    @Test
    fun `a blip says nothing`() {
        see(0, blue, couch)
        see(1_000, blue)

        assertEquals(emptyList<Any>(), see(2_500, blue, couch))
        // A later drop gets its own two seconds.
        assertEquals(emptyList<Any>(), see(4_000, blue))
    }

    @Test
    fun `swapping two controllers says nothing`() {
        see(0, blue, couch)

        assertEquals(emptyList<Any>(), see(1, blue.copy(player = 2), couch.copy(player = 1)))
    }

    @Test
    fun `a controller taken off its player or given one while on says nothing`() {
        see(0, blue, couch)

        assertEquals(emptyList<Any>(), see(1, blue, idle = listOf(couch.stableId)))
        assertEquals(emptyList<Any>(), see(5_000, blue, idle = listOf(couch.stableId)))
        assertEquals(emptyList<Any>(), see(6_000, blue, couch))
    }

    @Test
    fun `a controller that plays nobody comes and goes unannounced`() {
        see(0, blue)
        assertEquals(emptyList<Any>(), see(1, blue, idle = listOf("uniq/cc")))
        assertEquals(emptyList<Any>(), see(2, blue))
        assertFalse(announcer.isWaiting)
    }

    @Test
    fun `the named notice stands in for forwarding stopping and starting`() {
        see(0, blue)
        assertTrue(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))

        see(1_000)
        assertFalse(announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false))
        assertEquals(listOf(Left("Blue Xbox")), see(3_000))

        assertEquals(listOf(Joined("Blue Xbox", 1)), see(9_000, blue))
        assertFalse(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))
    }

    @Test
    fun `forwarding that stops and starts over a blip says nothing`() {
        see(0, blue)
        announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true)
        see(1_000)
        assertFalse(announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false))

        assertEquals(emptyList<Any>(), see(2_000, blue))
        assertFalse(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))
        assertFalse("nothing is owed once it is back", announcer.endSession())
    }

    @Test
    fun `a start after the only controller left is announced`() {
        val spare = PadPlayer("uniq/cc", 1, "Spare Pad")
        see(0, blue, idle = listOf(spare.stableId))
        announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true)
        see(1_000, idle = listOf(spare.stableId))
        announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false)
        assertEquals(listOf(Left("Blue Xbox")), see(3_000, idle = listOf(spare.stableId)))

        // On all along, so giving it the player names nobody.
        assertEquals(emptyList<Any>(), see(9_000, spare))
        assertTrue(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))
    }

    @Test
    fun `a stop held for a blip is announced once when forwarding does not come back`() {
        see(0, blue)
        announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true)
        see(1_000)
        announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false)
        assertFalse("still waiting for it", announcer.stopIsOverdue(1_000, mirrorRunning = false))

        see(2_000, blue)
        assertFalse(announcer.stopIsOverdue(2_000, mirrorRunning = false))
        assertFalse(announcer.stopIsOverdue(11_999, mirrorRunning = false))
        assertTrue(announcer.stopIsOverdue(12_000, mirrorRunning = false))
        assertFalse(announcer.stopIsOverdue(30_000, mirrorRunning = false))
        assertTrue("and so is the start after it", announcer.allows(MirrorStartAnnouncer.Notice.On, true))
    }

    @Test
    fun `a stop with every controller there is still announced`() {
        see(0, blue)
        announcer.allows(null, mirrorRunning = true)

        assertTrue(announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false))
        assertTrue(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))
    }

    @Test
    fun `a controller that joined others already playing does not hide a later start`() {
        see(0, blue)
        see(1, blue, couch)
        announcer.allows(null, mirrorRunning = true)

        assertTrue(announcer.allows(MirrorStartAnnouncer.Notice.On, mirrorRunning = true))
    }

    @Test
    fun `undocking while a controller is missing owes the stop it held`() {
        see(0, blue)
        see(1_000)
        announcer.allows(MirrorStartAnnouncer.Notice.Off, mirrorRunning = false)

        assertTrue(announcer.endSession())
        assertFalse(announcer.endSession())
        assertEquals("the next session starts afresh", emptyList<Any>(), see(9_000, couch))
    }
}
