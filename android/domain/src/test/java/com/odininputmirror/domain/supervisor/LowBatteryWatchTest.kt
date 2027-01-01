package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Joined
import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice.Low
import org.junit.Assert.assertEquals
import org.junit.Test

class LowBatteryWatchTest {
    private val announcer = PadAnnouncer()
    private var nowMs = 0L

    private fun pad(
        battery: Int?,
        id: String = "uniq/aa",
        player: Int = 1,
    ) = PadPlayer(id, player, "Pad $player", battery)

    private fun see(vararg players: PadPlayer) =
        announcer.observe(nowMs++, players.map { it.stableId }, players.toList())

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
    fun `it waits for a tick without another notice`() {
        val low = pad(10)
        val joining = pad(10, "uniq/bb", 2)
        see()

        assertEquals(listOf(Joined("Pad 1", 1), Joined("Pad 2", 2)), see(low, joining))
        assertEquals(listOf(Low("Pad 1", 10), Low("Pad 2", 10)), see(low, joining))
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
