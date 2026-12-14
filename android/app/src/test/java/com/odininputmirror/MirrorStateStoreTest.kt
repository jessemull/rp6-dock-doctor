package com.odininputmirror

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The supervisor's between-tick sleep, and the wake the UI sends it.
 *
 * Uses the injectable [MirrorStateStore.awaitNextTick] park hook so tests never wall-clock sleep.
 */
class MirrorStateStoreTest {

    @Before
    fun reset() {
        MirrorStateStore.setUiVisible(false)
        // Drain any pending wake left by a previous test.
        MirrorStateStore.awaitNextTick(1L) { _, _ -> }
    }

    @Test
    fun `a flip that lands before the wait is not lost`() {
        MirrorStateStore.setUiVisible(true)

        var parked = false
        MirrorStateStore.awaitNextTick(SLEEP_MS) { _, _ -> parked = true }

        assertFalse("parked even though a wake was already pending", parked)
    }

    @Test
    fun `a flip delivered while already waiting still cuts the wait short`() {
        val enteredWait = CountDownLatch(1)
        val done = CountDownLatch(1)
        val failed = AtomicBoolean(false)
        thread {
            try {
                MirrorStateStore.awaitNextTick(1L) { _, _ -> }
                enteredWait.countDown()
                MirrorStateStore.awaitNextTick(SLEEP_MS) { monitor, _ ->
                    // Block until setUiVisible notifies, without sleeping the full interval.
                    monitor.wait(SLEEP_MS)
                }
            } catch (t: Throwable) {
                failed.set(true)
            } finally {
                done.countDown()
            }
        }
        assertTrue("waiter never reached the sleep", enteredWait.await(2, TimeUnit.SECONDS))
        MirrorStateStore.setUiVisible(true)
        assertTrue("the waiter was never woken", done.await(2, TimeUnit.SECONDS))
        assertTrue(!failed.get())
    }

    @Test
    fun `a pending wake is consumed once, not replayed`() {
        MirrorStateStore.setUiVisible(true)
        MirrorStateStore.awaitNextTick(SLEEP_MS) { _, _ -> }

        val parks = AtomicInteger(0)
        MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS) { _, _ -> parks.incrementAndGet() }

        assertTrue("expected a real park after the wake was consumed", parks.get() == 1)
    }

    @Test
    fun `staying visible is not a new wake`() {
        MirrorStateStore.setUiVisible(true)
        MirrorStateStore.awaitNextTick(SLEEP_MS) { _, _ -> }

        MirrorStateStore.setUiVisible(true)
        val parks = AtomicInteger(0)
        MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS) { _, _ -> parks.incrementAndGet() }

        assertTrue("a no-op flip should not skip the next park", parks.get() == 1)
    }

    @Test
    fun `a system wake that lands mid-tick is not lost`() {
        MirrorStateStore.wake()

        var parked = false
        MirrorStateStore.awaitNextTick(SLEEP_MS) { _, _ -> parked = true }

        assertFalse("parked even though a system wake was already pending", parked)
    }

    @Test
    fun `a system wake cuts a wait already in progress short`() {
        val enteredWait = CountDownLatch(1)
        val done = CountDownLatch(1)
        thread {
            MirrorStateStore.awaitNextTick(1L) { _, _ -> }
            enteredWait.countDown()
            MirrorStateStore.awaitNextTick(SLEEP_MS) { monitor, _ ->
                monitor.wait(SLEEP_MS)
            }
            done.countDown()
        }
        assertTrue(enteredWait.await(2, TimeUnit.SECONDS))
        MirrorStateStore.wake()
        assertTrue("the waiter was never woken", done.await(2, TimeUnit.SECONDS))
    }

    private companion object {
        const val SLEEP_MS = 4_000L
        const val SHORT_SLEEP_MS = 400L
    }
}
