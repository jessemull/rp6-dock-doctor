package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControllerTestControllerTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    @Before
    fun installMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun aForwardedPressLightsItsSlotAndReleasingItGoesDark() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x130, 1), CaptureResult.Forwarded(EV_ABS, 0x10, 1))
            awaitUntil("A never lit") { controller.state.value.lit == setOf(SlotIcon.A, SlotIcon.DPAD_RIGHT) }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x130, 0), CaptureResult.Forwarded(EV_ABS, 0x10, 0))
            awaitUntil("A never went dark") {
                controller.state.value.lit
                    .isEmpty()
            }
        }

    @Test
    fun aMirrorThatIsNotRunningShowsTheBlocker() =
        runControllerTest {
            val process = FakeProcess().apply { monitorAccepted = false }
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the blocker was never shown") { controller.state.value.blocker != null }
        }

    @Test
    fun anUnreadableTargetShowsTheBlockerWithoutTouchingTheDaemon() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process, traits = null)
            controller.open("Pad")
            awaitUntil("the blocker was never shown") { controller.state.value.blocker != null }
            assertTrue(
                controller.state.value.slots
                    .isEmpty(),
            )
            assertTrue(process.calls.none { it == "beginMonitor" })
        }

    @Test
    fun openDoesNotStartMonitorUntilResume() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            assertTrue(process.calls.none { it == "beginMonitor" })
            controller.resume()
            awaitUntil("resume never started the monitor") { "beginMonitor" in process.calls }
        }

    @Test
    fun pauseDropsTheMonitorAndDarkensAndResumeListensAgain() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x130, 1))
            awaitUntil("A never lit") { SlotIcon.A in controller.state.value.lit }

            controller.pause()
            assertTrue(
                controller.state.value.lit
                    .isEmpty(),
            )
            assertTrue("endMonitor" in process.calls)

            val monitorsBefore = process.calls.count { it == "beginMonitor" }
            controller.resume()
            awaitUntil("resume never renewed the monitor") {
                process.calls.count { it == "beginMonitor" } > monitorsBefore
            }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x131, 1))
            awaitUntil("B never lit after resume") { SlotIcon.B in controller.state.value.lit }
        }

    @Test
    fun closeEndsMonitorAndClearsState() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            controller.close()
            awaitUntil("close never ended the monitor") { "endMonitor" in process.calls }
            assertTrue(!controller.state.value.open)
            assertTrue(
                controller.state.value.lit
                    .isEmpty(),
            )
        }

    @Test
    fun aProbeOnOpenSaysWhetherTheMirrorForwardsWithoutLeavingTheMonitorOn() =
        runControllerTest {
            val process = FakeProcess().apply { monitorAccepted = false }
            val controller = controller(process)
            controller.open("Pad", probe = true)
            awaitUntil("slots never loaded") { controller.state.value.open }
            assertEquals(MappingBlocker.TestNeedsForwarding, controller.state.value.blocker)

            val live = FakeProcess()
            val second = controller(live)
            second.open("Pad", probe = true)
            awaitUntil("slots never loaded") { second.state.value.open }
            assertEquals(null, second.state.value.blocker)
            assertEquals(listOf("beginMonitor", "endMonitor"), live.calls.toList())
        }

    @Test
    fun holdingSelectAndStartAsksToStopTestingButEitherAloneDoesNot() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x13b, 1))
            awaitUntil("Start never lit") { SlotIcon.MENU in controller.state.value.lit }
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            assertFalse(controller.state.value.exitRequested)

            process.push(CaptureResult.Forwarded(EV_KEY, 0x13a, 1))
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    /** Cancel the monitor before runTest drains the scheduler, or the poll loop never goes idle. */
    private fun runControllerTest(block: suspend kotlinx.coroutines.test.TestScope.() -> Unit) =
        runTest(dispatcher) {
            try {
                block()
            } finally {
                scope.cancel()
                scheduler.advanceUntilIdle()
            }
        }

    private fun controller(
        process: FakeProcess,
        traits: TargetTraits? = odinFallbackTraits(),
    ) = ControllerTestController(
        FakeDevices(traits),
        process,
        scope,
        ioDispatcher = dispatcher,
        mainDispatcher = dispatcher,
        nowMs = { scheduler.currentTime },
    )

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

    private class FakeDevices(
        private val traits: TargetTraits? = odinFallbackTraits(),
    ) : InputDeviceRepository {
        override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

        override fun targetTraits() = traits
    }

    private class FakeProcess : MirrorProcessRepository {
        val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

        @Volatile var monitorAccepted = true
        private val log = java.util.Collections.synchronizedList(mutableListOf<CaptureResult>())

        fun push(vararg results: CaptureResult) {
            log.addAll(results)
        }

        override fun beginMonitor(player: Int): Boolean {
            calls += "beginMonitor"
            return monitorAccepted
        }

        override fun endMonitor(player: Int): Boolean {
            calls += "endMonitor"
            return true
        }

        override fun readCaptures(offset: Long): CaptureRead =
            synchronized(log) {
                CaptureRead(results = log.drop(offset.toInt()), offset = log.size.toLong())
            }

        override fun clearCaptures() {
            calls += "clearCaptures"
            log.clear()
        }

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
