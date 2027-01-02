package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.ui.dockPadMatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class RawNavigatorTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val traits = odinFallbackTraits()
    private val gate = RawNavGate { scheduler.currentTime }

    @After
    fun tearDown() = scope.cancel()

    private fun meaning(mapping: ControllerMapping = ControllerMapping()) =
        ControllerMeaning(mapping, traits.axes, traits.axes, mappingSlots(traits))

    @Test
    fun rawPressesNavigateByTheControllersOwnMeaning() =
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }

            process.push(
                CaptureResult.Forwarded(EV_KEY, 0x131, 1),
                CaptureResult.Raw(EV_KEY, 0x130, 1),
                CaptureResult.Raw(EV_KEY, 0x130, 0),
                CaptureResult.Raw(EV_ABS, 0x11, 1),
                CaptureResult.Raw(EV_KEY, 0x131, 1),
                CaptureResult.Raw(EV_KEY, 0x134, 1),
            )
            awaitUntil("the presses never came through") { presses.size == 5 }
            assertEquals(
                listOf(
                    NavPress(NavKey.ACTIVATE, true),
                    NavPress(NavKey.ACTIVATE, false),
                    NavPress(NavKey.DOWN, true),
                    NavPress(NavKey.BACK, true),
                    NavPress(NavKey.RESET, true),
                ),
                presses,
            )
        }

    @Test
    fun theLeftStickNavigatesFromWhereItRests() =
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            process.push(CaptureResult.Rest(0x00, 128), CaptureResult.Rest(0x01, 128))
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }

            process.push(
                // A small drift is not a push.
                CaptureResult.Raw(EV_ABS, 0x01, 150),
                CaptureResult.Raw(EV_ABS, 0x01, 255),
                CaptureResult.Raw(EV_ABS, 0x01, 128),
                CaptureResult.Raw(EV_ABS, 0x00, 0),
                CaptureResult.Raw(EV_ABS, 0x00, 128),
            )
            awaitUntil("the pushes never came through") { presses.size == 4 }
            assertEquals(
                listOf(
                    NavPress(NavKey.DOWN, true),
                    NavPress(NavKey.DOWN, false),
                    NavPress(NavKey.LEFT, true),
                    NavPress(NavKey.LEFT, false),
                ),
                presses,
            )
        }

    @Test
    fun aRestReportedWhileNavigatingCountsToo() =
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }

            process.push(CaptureResult.Rest(0x01, 128), CaptureResult.Raw(EV_ABS, 0x01, 255))

            awaitUntil("the push never came through") { presses.isNotEmpty() }
            assertEquals(listOf(NavPress(NavKey.DOWN, true)), presses)
        }

    @Test
    fun aPressReadAsNavigationStopsIsDropped() =
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }

            process.push(CaptureResult.Raw(EV_ABS, 0x11, 1))
            process.onRead = { navigator.stop(endMonitor = false) }
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()

            assertEquals(emptyList<NavPress>(), presses)
            assertFalse(gate.live)
        }

    @Test
    fun reopeningRightAfterClosingKeepsTheNewMonitor() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }

            navigator.stop(endMonitor = true)
            navigator.start(2, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never restarted") { gate.live }

            assertEquals(listOf("beginMonitor", "endMonitor", "beginMonitor"), process.calls)
        }

    // On real threads: the daemon is slow to open the monitor while the screen closes and opens again.
    @Test
    fun aMonitorStillOpeningIsEndedBeforeTheNextOneBegins() {
        val process = FakeProcess()
        val opening = CountDownLatch(1)
        val answer = CountDownLatch(1)
        process.duringBegin = {
            opening.countDown()
            answer.await(5, TimeUnit.SECONDS)
        }
        // Two threads: one held by the slow daemon, one for whatever would go ahead without it.
        val pool = Executors.newFixedThreadPool(2) as ThreadPoolExecutor
        val io = pool.asCoroutineDispatcher()
        val threads = CoroutineScope(SupervisorJob() + io)
        try {
            val navigator = RawNavigator(process, gate, threads, io) { 0L }
            navigator.start(1, canMonitor = { true }) { meaning() }
            assertTrue("the monitor never began", opening.await(5, TimeUnit.SECONDS))

            navigator.stop(endMonitor = true)
            navigator.start(2, canMonitor = { true }) { meaning() }
            // Everything that can run without waiting for the first has run.
            awaitThreads("the other work never finished") { pool.activeCount == 1 && pool.queue.isEmpty() }
            answer.countDown()
            awaitThreads("the new monitor never opened") { gate.live }

            // Ended when the screen closed, and again once the slow one had opened.
            assertEquals(listOf("beginMonitor", "endMonitor", "endMonitor", "beginMonitor"), process.calls.toList())
        } finally {
            threads.cancel()
            pool.shutdownNow()
        }
    }

    private fun awaitThreads(
        message: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue(message, System.nanoTime() < deadline)
            Thread.onSpinWait()
        }
    }

    @Test
    fun theProfileStillApplies() {
        // A pad whose A arrives on B's code: its own meaning still says A.
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            val swapped = ControllerMapping(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130))))
            navigator.start(1, canMonitor = { true }) { meaning(swapped) }
            awaitUntil("the monitor never started") { gate.live }
            process.push(CaptureResult.Raw(EV_KEY, 0x131, 1))
            awaitUntil("the press never came through") { presses.isNotEmpty() }
            assertEquals(listOf(NavPress(NavKey.ACTIVATE, true)), presses)
        }
    }

    @Test
    fun aListeningStepIsNeverReopenedAsAMonitor() =
        runNavTest {
            val process = FakeProcess()
            var listening = true
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { !listening }) { meaning() }
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()
            assertFalse("beginMonitor" in process.calls)
            assertFalse(gate.live)

            listening = false
            navigator.stop(endMonitor = false)
            navigator.start(1, canMonitor = { !listening }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            val began = process.calls.count { it == "beginMonitor" }
            listening = true
            scheduler.advanceTimeBy(12_000)
            scheduler.runCurrent()
            assertEquals(began, process.calls.count { it == "beginMonitor" })
        }

    @Test
    fun theMonitorIsKeptAliveWhileNavigating() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            assertEquals(1, process.calls.count { it == "beginMonitor" })

            scheduler.advanceTimeBy(12_000)
            scheduler.runCurrent()

            assertEquals(3, process.calls.count { it == "beginMonitor" })
            assertTrue(gate.live)
        }

    @Test
    fun aMonitorThatIsRefusedOrHasNoMeaningNeverOpensTheGate() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { true }) { null }
            scheduler.runCurrent()
            assertTrue(process.calls.isEmpty())
            assertFalse(gate.live)

            process.monitorAccepted = false
            navigator.start(1, canMonitor = { true }) { meaning() }
            scheduler.runCurrent()
            assertEquals(listOf("beginMonitor"), process.calls)
            assertFalse(gate.live)
        }

    @Test
    fun stoppingEndsTheMonitorOnlyWhenAsked() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            navigator.stop(endMonitor = false)
            scheduler.runCurrent()
            assertFalse(gate.live)
            assertFalse("endMonitor" in process.calls)

            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never restarted") { gate.live }
            navigator.stop(endMonitor = true)
            awaitUntil("the monitor never ended") { "endMonitor" in process.calls }
        }

    @Test
    fun closingWhileTheControllerIsReadNeverStartsAMonitor() =
        runNavTest {
            val process = FakeProcess()
            val read = CompletableDeferred<Unit>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            // The real read blocks its thread, so cancelling does not interrupt it.
            navigator.start(1, canMonitor = { true }) { withContext(NonCancellable) { read.await() }.let { meaning() } }
            scheduler.runCurrent()

            navigator.stop(endMonitor = true)
            read.complete(Unit)
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()

            assertFalse("beginMonitor" in process.calls)
            assertFalse(gate.live)
        }

    @Test
    fun closingWhileTheMonitorStartsLeavesItOff() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            process.duringBegin = { navigator.stop(endMonitor = true) }
            navigator.start(1, canMonitor = { true }) { meaning() }
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()

            assertTrue("beginMonitor" in process.calls)
            assertEquals("endMonitor", process.calls.last())
            assertFalse(gate.live)
        }

    @Test
    fun closingWhileTheControllerIsReadAgainEndsTheMonitorAlreadyOn() =
        runNavTest {
            val process = FakeProcess()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            // As a reset does: stop without ending it, then read again.
            navigator.stop(endMonitor = false)
            val read = CompletableDeferred<Unit>()
            navigator.start(1, canMonitor = { true }) { withContext(NonCancellable) { read.await() }.let { meaning() } }
            scheduler.runCurrent()

            navigator.stop(endMonitor = true)
            scheduler.runCurrent()
            assertEquals("endMonitor", process.calls.last())
            read.complete(Unit)
            scheduler.runCurrent()
            assertEquals("endMonitor", process.calls.last())
        }

    @Test
    fun aPressReadBeforeAndroidDeliversItLeavesNothingWaiting() {
        gate.live = true
        scheduler.advanceTimeBy(1_000)
        gate.rawSeen()
        scheduler.advanceTimeBy(20)
        assertTrue(gate.shouldDrop(null))

        // After a pause Android delivers the next press first; its raw line follows.
        scheduler.advanceTimeBy(2_000)
        assertTrue(gate.shouldDrop(null))
        gate.rawSeen()
        scheduler.advanceTimeBy(2_000)
        assertTrue(gate.shouldDrop(null))
    }

    @Test
    fun aPressAndroidDeliversFirstIsMatchedByItsRawLine() {
        gate.live = true
        repeat(3) {
            scheduler.advanceTimeBy(2_000)
            assertTrue(gate.shouldDrop(null))
            scheduler.advanceTimeBy(30)
            gate.rawSeen()
        }
    }

    @Test
    fun aStreamThatBreaksRightAfterALineStillLetsThePadThrough() {
        gate.live = true
        scheduler.advanceTimeBy(1_000)
        gate.rawSeen()
        scheduler.advanceTimeBy(100)
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(500)
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(1_600)
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(600)
        assertFalse(gate.shouldDrop(null))
    }

    @Test
    fun onePressWithoutALineDoesNotLetTheNextOneThroughTwice() {
        gate.live = true
        // Another controller's press, which has no raw line.
        assertTrue(gate.shouldDrop(null))

        // Long after, this controller's: Android first, its line a moment later.
        scheduler.advanceTimeBy(5_000)
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(30)
        gate.rawSeen()
        scheduler.advanceTimeBy(5_000)
        assertTrue(gate.shouldDrop(null))
    }

    @Test
    fun theGateDropsPadEventsOnlyWhileRawLinesKeepAnswering() {
        assertFalse(gate.shouldDrop(null))
        gate.live = true
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(1_000)
        gate.rawSeen()
        scheduler.advanceTimeBy(1_000)
        assertTrue(gate.shouldDrop(null))
        // No raw line has answered for longer than the stream ever takes: let the pad through.
        scheduler.advanceTimeBy(1_600)
        assertTrue(gate.shouldDrop(null))
        scheduler.advanceTimeBy(600)
        assertFalse(gate.shouldDrop(null))
        gate.rawSeen()
        assertTrue(gate.shouldDrop(null))
        gate.live = false
        assertFalse(gate.shouldDrop(null))
    }

    @Test
    fun stoppingReleasesADirectionStillHeld() =
        runNavTest {
            val process = FakeProcess()
            val presses = mutableListOf<NavPress>()
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            scope.launch { navigator.presses.collect { presses += it } }
            navigator.start(1, canMonitor = { true }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            process.push(CaptureResult.Raw(EV_ABS, 0x11, 1))
            awaitUntil("the press never came through") { presses.isNotEmpty() }

            navigator.stop(endMonitor = false)
            scheduler.runCurrent()

            assertEquals(listOf(NavPress(NavKey.DOWN, true), NavPress(NavKey.DOWN, false)), presses)
        }

    @Test
    fun theGateKnowsWhatTheMappedControllerPlaysAsBeforeItOpens() =
        runNavTest {
            val navigator = RawNavigator(FakeProcess(), gate, scope, dispatcher) { scheduler.currentTime }
            val two = dockPadMatch(2)
            navigator.start(2, canMonitor = { true }, playsAs = { two.also { assertFalse(gate.live) } }) { meaning() }
            awaitUntil("the monitor never started") { gate.live }
            assertSame(two, gate.mapped)
        }

    @Test
    fun refreshingReadsTheMeaningAgainOnlyWhileNavigable() =
        runNavTest {
            val process = FakeProcess()
            var reads = 0
            val navigator = RawNavigator(process, gate, scope, dispatcher) { scheduler.currentTime }
            val navigation =
                SetupNavigation(navigator, canMonitor = { true }) {
                    NavSession(1, playsAs = { null }) {
                        reads++
                        meaning()
                    }
                }
            navigation.navigable(true)
            awaitUntil("the monitor never started") { gate.live }

            navigation.refresh()
            awaitUntil("the meaning was not read again") { reads == 2 && gate.live }

            navigation.navigable(false)
            navigation.refresh()
            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()
            assertEquals(2, reads)
            assertFalse(gate.live)
        }

    /** Cancel the loop before runTest drains the scheduler, or it never goes idle. */
    private fun runNavTest(block: suspend kotlinx.coroutines.test.TestScope.() -> Unit) =
        runTest(dispatcher) {
            try {
                block()
            } finally {
                scope.cancel()
                scheduler.advanceUntilIdle()
            }
        }

    private fun awaitUntil(
        message: String,
        condition: () -> Boolean,
    ) {
        repeat(2_000) {
            scheduler.runCurrent()
            if (condition()) return
            scheduler.advanceTimeBy(5)
        }
        throw AssertionError(message)
    }

    private class FakeProcess : MirrorProcessRepository {
        val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

        @Volatile var monitorAccepted = true

        /** Run once, inside the next read: what another thread does meanwhile. */
        var onRead: (() -> Unit)? = null
        private val log = java.util.Collections.synchronizedList(mutableListOf<CaptureResult>())

        fun push(vararg results: CaptureResult) {
            log.addAll(results)
        }

        /** Runs while the daemon is being asked, which blocks: what the screen does meanwhile. */
        var duringBegin: () -> Unit = {}

        override fun beginMonitor(player: Int): Boolean {
            calls += "beginMonitor"
            duringBegin()
            return monitorAccepted
        }

        override fun endMonitor(player: Int): Boolean {
            calls += "endMonitor"
            return true
        }

        override fun readCaptures(offset: Long): CaptureRead {
            onRead?.also { onRead = null }?.invoke()
            return synchronized(log) {
                CaptureRead(results = log.drop(offset.toInt()), offset = log.size.toLong())
            }
        }

        override fun clearCaptures() = log.clear()

        override fun beginCapture(
            kind: CaptureKind,
            player: Int,
        ) = false

        override fun endCapture(player: Int) = true

        override fun start(request: MirrorStartRequest) = Unit

        override fun stop() = Unit

        override fun isRunning() = true

        override fun clearProcessFiles() = Unit

        override fun healOrphanedHideNodes() = Unit

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
            extraMappings: Map<Int, ControllerMapping>,
        ) = true

        override fun appliedConfigGeneration(): Long? = 0L
    }

    private companion object {
        const val EV_KEY = 1
        const val EV_ABS = 3
    }
}
