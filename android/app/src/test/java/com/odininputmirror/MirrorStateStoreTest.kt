package com.odininputmirror

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The supervisor's between-tick sleep, and the wake the UI sends it. Runs on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class MirrorStateStoreTest {
    @Before
    fun reset() =
        runTest {
            MirrorStateStore.setUiVisible(false)
            MirrorStateStore.wakeUnlessJustShown()
            // Drain any pending wake left by a previous test.
            MirrorStateStore.awaitNextTick(1L)
        }

    @Test
    fun `a flip that lands before the wait is not lost`() =
        runTest {
            MirrorStateStore.setUiVisible(true)

            MirrorStateStore.awaitNextTick(SLEEP_MS)

            assertEquals("waited even though a wake was already pending", 0L, currentTime)
        }

    @Test
    fun `a flip delivered while already waiting still cuts the wait short`() =
        runTest {
            val waiter = launch { MirrorStateStore.awaitNextTick(SLEEP_MS) }
            advanceTimeBy(100L)
            MirrorStateStore.setUiVisible(true)
            runCurrent()

            assertTrue("the waiter was never woken", waiter.isCompleted)
            assertEquals(100L, currentTime)
        }

    @Test
    fun `a pending wake is consumed once, not replayed`() =
        runTest {
            MirrorStateStore.setUiVisible(true)
            MirrorStateStore.awaitNextTick(SLEEP_MS)

            MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS)

            assertEquals("expected a full wait after the wake was consumed", SHORT_SLEEP_MS, currentTime)
        }

    @Test
    fun `staying visible is not a new wake`() =
        runTest {
            MirrorStateStore.setUiVisible(true)
            MirrorStateStore.awaitNextTick(SLEEP_MS)

            MirrorStateStore.setUiVisible(true)
            MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS)

            assertEquals("a no-op flip should not skip the next wait", SHORT_SLEEP_MS, currentTime)
        }

    @Test
    fun `a system wake that lands mid-tick is not lost`() =
        runTest {
            MirrorStateStore.wake()

            MirrorStateStore.awaitNextTick(SLEEP_MS)

            assertEquals(0L, currentTime)
        }

    @Test
    fun `several wakes collapse into one`() =
        runTest {
            MirrorStateStore.wake()
            MirrorStateStore.wake()
            MirrorStateStore.awaitNextTick(SLEEP_MS)

            MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS)

            assertEquals(SHORT_SLEEP_MS, currentTime)
        }

    @Test
    fun `a resume wakes the supervisor only when showing the app has not`() =
        runTest {
            MirrorStateStore.setUiVisible(true)
            MirrorStateStore.awaitNextTick(SLEEP_MS)
            MirrorStateStore.wakeUnlessJustShown()
            MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS)
            assertEquals("woke a second time for one showing", SHORT_SLEEP_MS, currentTime)

            // Back from a dialog: the app was never hidden.
            MirrorStateStore.wakeUnlessJustShown()
            MirrorStateStore.awaitNextTick(SLEEP_MS)
            assertEquals("waited out the sleep", SHORT_SLEEP_MS, currentTime)
        }

    @Test
    fun `showing the app leaves the wake to a start that already sends one`() =
        runTest {
            MirrorStateStore.setUiVisible(true, wake = false)
            assertTrue(MirrorStateStore.uiVisible)
            MirrorStateStore.wakeUnlessJustShown()
            MirrorStateStore.awaitNextTick(SHORT_SLEEP_MS)
            assertEquals(SHORT_SLEEP_MS, currentTime)
        }

    private companion object {
        const val SLEEP_MS = 4_000L
        const val SHORT_SLEEP_MS = 400L
    }
}
