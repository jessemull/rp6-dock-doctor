package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.FaceLink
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
import org.junit.Assert.assertSame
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
    fun aKernelLayoutTriggerLightsFromThePadMeaning() =
        runControllerTest {
            val process = FakeProcess()
            val mapping =
                com.odininputmirror.domain.model.ControllerMapping(
                    listOf(
                        com.odininputmirror.domain.model.Binding(
                            com.odininputmirror.domain.model.ControlRef
                                .half(0x02, 1),
                            com.odininputmirror.domain.model.ControlRef
                                .half(0x0a, 1),
                        ),
                    ),
                )
            val traits = odinFallbackTraits()
            val controller =
                ControllerTestController(
                    FakeDevices(traits),
                    process,
                    scope,
                    ioDispatcher = dispatcher,
                    mainDispatcher = dispatcher,
                    nowMs = { scheduler.currentTime },
                    meaningFor = { _, _, _ ->
                        com.odininputmirror.domain.profile.ControllerMeaning(
                            mapping,
                            setOf(0x00, 0x01, 0x02, 0x05),
                            traits.axes,
                            com.odininputmirror.domain.model
                                .mappingSlots(traits),
                        )
                    },
                )
            controller.open(
                "Pad",
                key =
                    com.odininputmirror.domain.model
                        .MappingKey("045e:02e0"),
                sourcePath = "/dev/input/event9",
            )
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            process.push(CaptureResult.Raw(EV_ABS, 0x02, 0), CaptureResult.Raw(EV_ABS, 0x02, 255))
            awaitUntil("the left trigger never lit") { SlotIcon.LEFT_TRIGGER in controller.state.value.lit }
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
            // Even asked to light presses, there is nothing to read them against.
            controller.resume()
            assertTrue(process.calls.none { it == "beginMonitor" })
        }

    @Test
    fun closingWhileTheSlotsAreReadLeavesTheTestClosed() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad")
            controller.close()
            awaitUntil("close never dropped the monitor") { "endMonitor" in process.calls }
            scheduler.advanceUntilIdle()
            assertTrue(!controller.state.value.open)
        }

    @Test
    fun anAndroidAxisRestsAtZeroEvenWhenTheFirstValueIsAFullPush() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad", axesRestAtZero = true)
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            controller.resume()
            awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
            process.push(CaptureResult.Raw(EV_ABS, 0x00, 32_767))
            awaitUntil("the first push did not light") {
                controller.state.value.lit == setOf(SlotIcon.LEFT_STICK_RIGHT)
            }
            // Back near rest, jitter lights nothing.
            process.push(CaptureResult.Raw(EV_ABS, 0x00, 300))
            awaitUntil("the stick never went dark") {
                controller.state.value.lit
                    .isEmpty()
            }
        }

    @Test
    fun aDockedStickRestsWhereTheDaemonSaysEvenWhenTheFirstValueIsAFullPush() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(CaptureResult.Rest(0x00, 128), CaptureResult.Raw(EV_ABS, 0x00, 255))
            awaitUntil("the first push did not light") {
                controller.state.value.lit == setOf(SlotIcon.LEFT_STICK_RIGHT)
            }
            process.push(CaptureResult.Raw(EV_ABS, 0x00, 128))
            awaitUntil("letting go lit the other way") {
                controller.state.value.lit
                    .isEmpty()
            }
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

    @Test
    fun selectAndStartStopTestingWithSelectRemapped() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(
                CaptureResult.Raw(EV_KEY, 0x13a, 1),
                CaptureResult.Forwarded(EV_KEY, 0x130, 1),
                CaptureResult.Raw(EV_KEY, 0x13b, 1),
                CaptureResult.Forwarded(EV_KEY, 0x13b, 1),
            )
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    @Test
    fun selectAndStartStopTestingWithStartRemapped() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(
                CaptureResult.Raw(EV_KEY, 0x13a, 1),
                CaptureResult.Forwarded(EV_KEY, 0x13a, 1),
                CaptureResult.Raw(EV_KEY, 0x13b, 1),
                CaptureResult.Forwarded(EV_KEY, 0x130, 1),
            )
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    @Test
    fun selectAndStartStopTestingWithBothRemapped() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(
                CaptureResult.Raw(EV_KEY, 0x13a, 1),
                CaptureResult.Forwarded(EV_KEY, 0x130, 1),
                CaptureResult.Raw(EV_KEY, 0x13b, 1),
                CaptureResult.Forwarded(EV_KEY, 0x131, 1),
            )
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    // With the two swapped, one button is physically one and arrives as the other.
    @Test
    fun oneSwappedButtonHeldAloneDoesNotStopTesting() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(CaptureResult.Raw(EV_KEY, 0x13a, 1), CaptureResult.Forwarded(EV_KEY, 0x13b, 1))
            awaitUntil("Select never lit") { SlotIcon.VIEW in controller.state.value.lit }
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            assertFalse(controller.state.value.exitRequested)
        }

    // The whole setup screen reads the state, so a bar filling must not change it.
    @Test
    fun theHoldFillsWithoutChangingTheScreensState() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(CaptureResult.Raw(EV_KEY, 0x13a, 1), CaptureResult.Raw(EV_KEY, 0x13b, 1))
            awaitUntil("the hold never started") { controller.exitHold.value > 0f }
            val state = controller.state.value
            val begun = controller.exitHold.value
            awaitUntil("the hold never filled") { controller.exitHold.value > begun }
            assertSame(state, controller.state.value)
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    @Test
    fun lettingGoEarlyDoesNotStopTesting() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(CaptureResult.Raw(EV_KEY, 0x13a, 1), CaptureResult.Raw(EV_KEY, 0x13b, 1))
            awaitUntil("the hold never started") { controller.exitHold.value > 0f }
            process.push(CaptureResult.Raw(EV_KEY, 0x13b, 0))
            awaitUntil("letting go never cleared the hold") { controller.exitHold.value == 0f }
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            assertFalse(controller.state.value.exitRequested)
        }

    // Select remapped, so the hold rests on what was received as Select and Start.
    @Test
    fun lettingGoOfAReceivedButtonDoesNotStopTesting() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(CaptureResult.Forwarded(EV_KEY, 0x13a, 1), CaptureResult.Forwarded(EV_KEY, 0x13b, 1))
            awaitUntil("the hold never started") { controller.exitHold.value > 0f }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x13a, 0))
            awaitUntil("letting go never cleared the hold") { controller.exitHold.value == 0f }
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            assertFalse(controller.state.value.exitRequested)
        }

    // A press lights the button that was pressed. The tile says what that press does.

    @Test
    fun aRemappedButtonLightsTheButtonThatWasPressed() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            controller.follow(FaceLink.NONE)
            process.push(CaptureResult.Raw(EV_KEY, 0x136, 1))
            awaitUntil("the remapped bumper did not light the bumper") {
                controller.state.value.lit == setOf(SlotIcon.LEFT_BUMPER)
            }
            process.push(CaptureResult.Raw(EV_KEY, 0x136, 0))
            awaitUntil("the bumper never went dark") {
                controller.state.value.lit
                    .isEmpty()
            }
        }

    @Test
    fun swappedFaceButtonsLightTheButtonThatWasPressed() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            controller.follow(FaceLink.NONE)
            process.push(CaptureResult.Raw(EV_KEY, 0x133, 1))
            awaitUntil("X swapped with Y did not light X") {
                controller.state.value.lit == setOf(SlotIcon.X)
            }
            process.push(
                CaptureResult.Raw(EV_KEY, 0x133, 0),
                CaptureResult.Raw(EV_KEY, 0x134, 1),
            )
            awaitUntil("Y swapped with X did not light Y") {
                controller.state.value.lit == setOf(SlotIcon.Y)
            }
        }

    @Test
    fun thisPadLightsTheButtonThatWasPressedWhenFaceButtonsShareX() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            controller.follow(n30)
            for (press in listOf(0x130 to SlotIcon.A, 0x131 to SlotIcon.B, 0x133 to SlotIcon.X, 0x134 to SlotIcon.Y)) {
                process.push(CaptureResult.Raw(EV_KEY, press.first, 1))
                awaitUntil("$press did not light the button that was pressed") {
                    controller.state.value.lit == setOf(press.second)
                }
                process.push(CaptureResult.Raw(EV_KEY, press.first, 0))
                awaitUntil("$press never went dark") {
                    controller.state.value.lit
                        .isEmpty()
                }
            }
        }

    @Test
    fun twoHeldButtonsLightTheButtonsThatWerePressed() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            controller.follow(FaceLink.NONE)
            process.push(
                CaptureResult.Raw(EV_KEY, 0x133, 1),
                CaptureResult.Raw(EV_KEY, 0x136, 1),
            )
            awaitUntil("holding X and the bumper did not light those two buttons") {
                controller.state.value.lit == setOf(SlotIcon.X, SlotIcon.LEFT_BUMPER)
            }
            process.push(
                CaptureResult.Raw(EV_KEY, 0x133, 0),
                CaptureResult.Raw(EV_KEY, 0x136, 0),
            )
            awaitUntil("the held buttons never went dark") {
                controller.state.value.lit
                    .isEmpty()
            }
        }

    @Test
    fun aPadNotBeingForwardedIsBlockedWithoutAskingTheDaemon() =
        runControllerTest {
            val process = FakeProcess()
            val controller = controller(process)
            controller.open("Pad", player = 2, probe = true, unforwarded = true)
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }

            assertEquals(MappingBlocker.TestNeedsForwarding, controller.state.value.blocker)
            assertFalse("beginMonitor" in process.calls)
        }

    @Test
    fun aDockPadIsReadWithTheRearButtons() =
        runControllerTest {
            val controller = controller(FakeProcess())
            controller.open("Pad", player = 2, probe = true, unforwarded = true)
            awaitUntil("slots never loaded") {
                controller.state.value.slots
                    .isNotEmpty()
            }
            assertTrue(
                controller.state.value.slots
                    .any { it.role == GamepadRole.M1 },
            )
        }

    @Test
    fun theMonitorIsKeptAliveWhileTesting() =
        runControllerTest {
            val process = FakeProcess()
            openTest(process)
            assertEquals(1, process.calls.count { it == "beginMonitor" })
            scheduler.advanceTimeBy(21_000)
            scheduler.runCurrent()
            assertEquals(3, process.calls.count { it == "beginMonitor" })
        }

    // Another button, one the layout does not know, or the D-pad.
    @Test
    fun otherControlsNeitherStartNorEndTheExitHold() =
        runControllerTest {
            val process = FakeProcess()
            val controller = openTest(process)
            process.push(
                CaptureResult.Raw(EV_ABS, 0x10, 1),
                CaptureResult.Raw(EV_KEY, 0x2ff, 1),
                CaptureResult.Raw(EV_KEY, 0x13a, 1),
                CaptureResult.Forwarded(EV_ABS, 0x10, 1),
                CaptureResult.Forwarded(EV_KEY, 0x130, 1),
            )
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            assertEquals(0f, controller.exitHold.value)

            process.push(CaptureResult.Raw(EV_KEY, 0x13b, 1))
            awaitUntil("the hold never started") { controller.exitHold.value > 0f }
            process.push(CaptureResult.Raw(EV_KEY, 0x2ff, 0), CaptureResult.Raw(EV_ABS, 0x10, 0))
            awaitUntil("holding both never asked to stop") { controller.state.value.exitRequested }
        }

    @Test
    fun losingTheMonitorDarkensWhatWasLit() =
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
            awaitUntil("A never lit") { controller.state.value.lit == setOf(SlotIcon.A) }
            process.push(CaptureResult.Forwarded(EV_KEY, 0x13a, 1), CaptureResult.Forwarded(EV_KEY, 0x13b, 1))
            awaitUntil("the exit hold never started") { controller.exitHold.value > 0f }

            process.monitorAccepted = false
            awaitUntil("the loss was never seen") { controller.state.value.blocker != null }

            assertEquals(MappingBlocker.TestNeedsForwarding, controller.state.value.blocker)
            assertEquals(0f, controller.exitHold.value)

            assertTrue(
                controller.state.value.lit
                    .isEmpty(),
            )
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

    private suspend fun openTest(process: FakeProcess): ControllerTestController {
        val controller = controller(process)
        controller.open("Pad")
        awaitUntil("slots never loaded") {
            controller.state.value.slots
                .isNotEmpty()
        }
        controller.resume()
        awaitUntil("the monitor never started") { "beginMonitor" in process.calls }
        return controller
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

        override fun dockPadTraits() = DOCK_PAD_TRAITS.copy(rearKeys = true)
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
        val n30 =
            FaceLink(
                profileOf =
                    mapOf(
                        GamepadRole.A to GamepadRole.B,
                        GamepadRole.B to GamepadRole.A,
                        GamepadRole.X to GamepadRole.Y,
                        GamepadRole.Y to GamepadRole.X,
                    ),
            )
    }
}
