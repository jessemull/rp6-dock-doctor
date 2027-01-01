package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.supervisor.LiveSettingsWatch.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveSettingsWatchTest {
    private var now = 0L

    private fun tick() = now.also { now += 2_500L }

    @Test
    fun `a generation is pushed a few times before anything drastic`() {
        val watch = LiveSettingsWatch(maxPushes = 3)

        assertEquals(listOf(Action.Push, Action.Push, Action.Push), List(3) { watch.next(5L, tick()) })
    }

    @Test
    fun `a daemon that never adopts the generation is restarted once, then left alone`() {
        val watch = LiveSettingsWatch(maxPushes = 2)
        repeat(2) { watch.next(5L, tick()) }

        assertEquals(Action.Restart, watch.next(5L, tick()))
        // A second restart would flash the pad visible again for a change the first one already
        // delivered through the command-line flags.
        assertEquals(Action.Hold, watch.next(5L, tick()))
        assertEquals(Action.Hold, watch.next(5L, tick()))
    }

    @Test
    fun `a newer generation starts the count over`() {
        val watch = LiveSettingsWatch(maxPushes = 1)
        watch.next(5L, tick())
        watch.next(5L, tick())
        watch.next(5L, tick())

        assertEquals(Action.Push, watch.next(6L, tick()))
        assertEquals(Action.Restart, watch.next(6L, tick()))
    }

    @Test
    fun `ticks woken before the daemon could answer are not counted against it`() {
        val watch = LiveSettingsWatch(maxPushes = 1, ackMs = 1_500L)

        assertEquals(Action.Push, watch.next(5L, 10_000L))
        assertEquals(Action.Wait, watch.next(5L, 10_200L))
        assertEquals(Action.Wait, watch.next(5L, 11_499L))
        assertEquals("another change goes out at once", Action.Push, watch.next(6L, 11_499L))
        assertEquals(Action.Restart, watch.next(6L, 13_000L))
    }
}
