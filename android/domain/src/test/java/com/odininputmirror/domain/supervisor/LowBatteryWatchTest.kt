package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Joined
import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Low
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LowBatteryWatchTest {
    private val announcer = PadAnnouncer()
    private var nowMs = 0L

    private fun pad(
        battery: Int?,
        id: String = "uniq/aa",
        player: Int = 1,
    ) = PadPlayer(id, player, "Pad $player", battery)

    private fun look(vararg players: PadPlayer) =
        announcer.observe(nowMs, players.map { it.stableId }, players.toList())

    /** One look at the controllers, once any earlier notice has been read. */
    private fun see(vararg players: PadPlayer): List<PadAnnouncer.Notice> {
        nowMs += PadAnnouncer.READ_MS
        return look(*players) + announcer.lowBatteries(nowMs, isOnDue = false)
    }

    @Test
    fun `a low battery is said once, from 15 percent`() {
        see(pad(null))
        assertEquals(emptyList<Any>(), see(pad(null)))
        assertEquals(emptyList<Any>(), see(pad(16)))
        assertEquals(listOf(Low("Pad 1", 15)), see(pad(15)))
        assertEquals(emptyList<Any>(), see(pad(9)))
    }

    @Test
    fun `it is said again only after the level was above 20`() {
        see(pad(15))
        assertEquals(1, see(pad(15)).size)
        see(pad(20))
        assertEquals(emptyList<Any>(), see(pad(15)))
        see(pad(21))
        assertEquals(listOf(Low("Pad 1", 15)), see(pad(15)))
    }

    @Test
    fun `turning the controller off or docking again does not repeat it`() {
        see(pad(10))
        assertEquals(1, see(pad(10)).size)
        // Listed without a level until it has been read.
        see(pad(null))
        assertEquals(emptyList<Any>(), see(pad(10)))

        announcer.endSession()
        see(pad(10))
        assertEquals(emptyList<Any>(), see(pad(10)))
    }

    @Test
    fun `it waits until the notice before it has been read`() {
        val low = pad(10)
        val joining = pad(10, "uniq/bb", 2)
        see()

        assertEquals(listOf(Joined("Pad 1", 1), Joined("Pad 2", 2)), see(low, joining))
        assertEquals(PadAnnouncer.READ_MS, announcer.nextCheckMs(nowMs))
        nowMs += PadAnnouncer.READ_MS - 1
        assertEquals(emptyList<Any>(), announcer.lowBatteries(nowMs, isOnDue = false))
        nowMs++
        assertEquals(listOf(Low("Pad 1", 10), Low("Pad 2", 10)), announcer.lowBatteries(nowMs, isOnDue = false))
        assertNull("nothing left to say", announcer.nextCheckMs(nowMs))
    }

    @Test
    fun `it waits while activated is still due`() {
        see()
        look(pad(10))
        nowMs += PadAnnouncer.READ_MS

        assertEquals(emptyList<Any>(), announcer.lowBatteries(nowMs, isOnDue = true))
        assertEquals(listOf(Low("Pad 1", 10)), announcer.lowBatteries(nowMs, isOnDue = false))
    }

    @Test
    fun `no more are said at once than a pop-up has lines`() {
        val pads = (1..3).map { pad(5, "uniq/$it", it) }.toTypedArray()
        see(*pads)

        assertEquals(listOf(Low("Pad 1", 5), Low("Pad 2", 5)), see(*pads))
        assertEquals(listOf(Low("Pad 3", 5)), see(*pads))
        assertEquals(emptyList<Any>(), see(*pads))
    }
}
