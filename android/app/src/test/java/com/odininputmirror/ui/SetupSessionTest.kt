package com.odininputmirror.ui

import android.app.Application
import android.content.Context
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadLayouts
import com.odininputmirror.data.PadReading
import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.FaceSide
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.PressSource
import com.odininputmirror.ui.profile.ControllerTestController
import com.odininputmirror.ui.profile.MappingBlocker
import com.odininputmirror.ui.profile.MappingWizardController
import com.odininputmirror.ui.profile.PadLayout
import com.odininputmirror.ui.profile.PadLayoutController
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.profile.RawNavigator
import com.odininputmirror.ui.profile.RemapController
import com.odininputmirror.ui.profile.SetupNavigation
import com.odininputmirror.ui.profile.UndockedSetup
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SetupSessionTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)
    private val now = Dispatchers.Unconfined
    private val scope = CoroutineScope(now)
    private val layouts = PadLayouts(context.getSharedPreferences("layouts-test", Context.MODE_PRIVATE))
    private val state = MutableStateFlow(MirrorUiState())

    private fun session(
        scope: CoroutineScope = this.scope,
        wizard: MappingWizardController? = null,
        test: ControllerTestController? = null,
        io: CoroutineDispatcher = now,
        drawing: PadLayoutController = PadLayoutController(layouts, scope, now),
        reads: SetupReads = SetupReads({ null }, graph::readPad),
        onSaved: () -> Unit = {},
    ): ControllerSetupController {
        val process = graph.processRepository
        val undocked =
            UndockedSetup(
                com.odininputmirror.ui.profile
                    .SetupPressSource(graph.processRepository),
                graph.inputDeviceRepository,
            ) { _, _, _ -> null }
        return ControllerSetupController(
            appContext = context,
            graph = graph,
            io = io,
            scope = scope,
            state = state,
            undocked = undocked,
            mappingWizard =
                wizard ?: MappingWizardController(
                    profiles = graph.profileRepository,
                    devices = graph.inputDeviceRepository,
                    process = process,
                    settings = graph.settingsRepository,
                    runtime = graph.runtimeRepository,
                    scope = scope,
                    ioDispatcher = now,
                    mainDispatcher = now,
                ),
            remapEditor =
                RemapController(
                    graph.profileRepository,
                    graph.inputDeviceRepository,
                    graph.settingsRepository,
                    scope,
                    now,
                    onSaved,
                ),
            controllerTest =
                test ?: ControllerTestController(
                    devices = graph.inputDeviceRepository,
                    process = process,
                    scope = scope,
                    meaningFor = { _, _, _ -> null },
                    ioDispatcher = now,
                    mainDispatcher = now,
                ),
            padLayout = drawing,
            navigation =
                SetupNavigation(RawNavigator(process, RawNavGate.shared, scope, now), { true }, {}) { null },
            reads = reads,
        )
    }

    @Test
    fun openingWithNoControllerSaysSoAndShowsNothing() {
        val session = session()

        session.open(1)

        assertFalse(state.value.setupShown)
        assertNotNull(state.value.message)
        assertNull(session.target)
    }

    /** A running mirror forwarding one pad, as the heartbeat and the launch record show it. */
    private fun forwardedPad(): ControllerDevice {
        File(context.filesDir, "input_mirror.heartbeat").writeText("1\n")
        graph.runtimeRepository.saveStarted(
            MirrorStartRequest("/dev/input/event9", "/dev/input/event2", homeAsBack = false, selectR1Home = false),
            startedAt = 0L,
        )
        return ControllerDevice("Pad", "/dev/input/event9", "guid", 1, mappingKey = MappingKey("045e:02e0"))
    }

    @Test
    fun switchingToAPlayerWithNoControllerClosesTheScreenAndSaysSo() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val session = session()
        session.open(1)
        assertNotNull(session.target)

        session.open(2)

        assertNull(session.target)
        assertFalse(state.value.setupShown)
        assertNotNull(state.value.message)
    }

    @Test
    fun closingWhileTheSetupIsStillOpeningLeavesItClosed() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val queued = StandardTestDispatcher()
        val session = session(scope = CoroutineScope(queued))

        session.open(1)
        session.close()
        queued.scheduler.advanceUntilIdle()

        assertNull(session.target)
        assertFalse(state.value.setupShown)
    }

    @Test
    fun mapControlsOpensTheWizardForThePadOnScreen() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val wizard =
            MappingWizardController(
                profiles = graph.profileRepository,
                devices = graph.inputDeviceRepository,
                process = graph.processRepository,
                settings = graph.settingsRepository,
                runtime = graph.runtimeRepository,
                scope = scope,
                ioDispatcher = now,
                mainDispatcher = now,
            )
        val session = session(wizard = wizard)
        session.mapControls()
        assertFalse(wizard.state.value.open)
        session.open(1)

        session.mapControls()

        assertTrue(wizard.state.value.open)
        assertEquals("Pad", wizard.state.value.controllerName)
    }

    @Test
    fun resetPutsBackOnlyThePadOnScreen() {
        val model = "045e:02e0"
        val pad = MappingKey("$model/uniq/a")
        val twin = MappingKey("$model/uniq/b")
        val swapped = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)))
        graph.profileRepository.saveRemaps(pad, swapped)
        graph.profileRepository.saveRemaps(twin, swapped)
        state.value =
            MirrorUiState(
                externalDevice =
                    ControllerDevice(
                        "Pad",
                        "/dev/input/event9",
                        "guid",
                        1,
                        stableId = "uniq/a",
                        mappingKey = pad,
                    ),
            )
        forwardedPad()
        val generations = mutableListOf<Long>()

        fun generation() = graph.settingsRepository.getSettings().configGeneration
        val before = generation()
        val session = session(onSaved = { generations += generation() })
        session.open(1)
        session.resetToDefault()
        assertEquals("told once, after the new generation is stored", listOf(before + 1), generations)

        assertEquals(Remaps(), graph.profileRepository.remaps(pad))
        assertEquals(swapped, graph.profileRepository.remaps(twin))
    }

    @Test
    fun resetWhileAnotherPlayersPadIsBeingReadLeavesPlayerOnesAlone() {
        val pad = forwardedPad()
        val swapped = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)))
        graph.profileRepository.saveRemaps(checkNotNull(pad.mappingKey), swapped)
        state.value = MirrorUiState(externalDevice = pad)
        val queued = StandardTestDispatcher()
        val session = session(scope = CoroutineScope(queued))
        session.open(1)
        queued.scheduler.advanceUntilIdle()
        assertNotNull(session.target)

        session.open(2)
        session.resetToDefault()
        queued.scheduler.advanceUntilIdle()

        assertEquals(swapped, graph.profileRepository.remaps(checkNotNull(pad.mappingKey)))
    }

    @Test
    fun choosingAnotherControllerWhileOneIsReadSwitchesToIt() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val queued = StandardTestDispatcher()
        val session = session(scope = CoroutineScope(queued))
        // Player 2 has no pad here, so its setup would end in a refusal.
        session.open(2)
        session.open(1)
        queued.scheduler.advanceUntilIdle()

        assertEquals(1, session.target?.player)
        assertEquals(1, state.value.setupPlayer)
        assertNull(state.value.message)
    }

    @Test
    fun thePickerShowsTheControllerAskedForWhileItIsRead() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val queued = StandardTestDispatcher()
        val session = session(scope = CoroutineScope(queued))

        session.open(2)
        assertEquals(2, state.value.setupChosenPlayer)
        session.open(1)

        assertEquals(1, state.value.setupChosenPlayer)
    }

    @Test
    fun aSecondSwitchStillWaitsForTheReadBeingLeft() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val queued = StandardTestDispatcher()
        val slow = StandardTestDispatcher()
        val session = session(scope = CoroutineScope(queued), io = slow)
        session.open(2)
        queued.scheduler.runCurrent()
        session.open(3)
        queued.scheduler.runCurrent()
        session.open(1)
        state.update { it.copy(setupName = "still waiting") }
        queued.scheduler.runCurrent()

        // The first read has not come back, so nothing may be opened yet.
        assertEquals("still waiting", state.value.setupName)

        repeat(10) {
            slow.scheduler.advanceUntilIdle()
            queued.scheduler.advanceUntilIdle()
        }
        assertEquals(1, session.target?.player)
    }

    @Test
    fun setupClosesWhenTheDockChangesUnderIt() {
        state.value = MirrorUiState(externalDevice = forwardedPad(), docked = true)
        val session = session()
        session.open(1)

        session.onDockStatus(docked = true, running = true)
        assertNotNull(session.target)
        session.onDockStatus(docked = false, running = false)

        assertNull(session.target)
        assertFalse(state.value.setupShown)
        assertEquals(context.getString(R.string.mirror_dock_changed_setup_closed), state.value.message)
    }

    @Test
    fun aControllerThatGoesAwayIsSaidToBeDisconnectedAndReadAgainOnReturn() {
        val pad = forwardedPad()
        val builtIn =
            ControllerDevice("Retroid Pocket Controller", "/dev/input/event5", "builtin", 1, isInternal = true)
        state.value = MirrorUiState(externalDevice = pad, docked = true)
        val session = session()
        session.open(1)

        session.onControllers(emptyList(), running = true)
        assertFalse(state.value.setupDisconnected)

        session.onControllers(listOf(builtIn), running = true)
        assertTrue(state.value.setupDisconnected)
        val before = session.target

        session.onControllers(listOf(builtIn, pad), running = true)

        assertFalse(state.value.setupDisconnected)
        assertTrue(state.value.setupShown)
        assertNotNull(session.target)
        assertTrue(before !== session.target)
    }

    @Test
    fun aDockedPlayerWithNoDockPadCannotTestOrMap() {
        forwardedPad()
        graph.settingsRepository.setControllerSlotIds(listOf("", "uniq/b", "", ""), null)
        val second =
            ControllerDevice(
                "Second",
                "/dev/input/event10",
                "guid2",
                2,
                stableId = "uniq/b",
                mappingKey = MappingKey("054c:0ce6"),
            )
        state.value = MirrorUiState(devices = listOf(second), docked = true)
        // A daemon that would accept the monitor, as the fifo write does for a slot it does not run.
        val accepting =
            object : PressSource by graph.processRepository {
                override fun beginMonitor(player: Int) = true

                override fun endMonitor(player: Int) = true
            }
        val test =
            ControllerTestController(
                devices = graph.inputDeviceRepository,
                process = accepting,
                scope = scope,
                ioDispatcher = now,
                mainDispatcher = now,
            )

        session(test = test).open(2)

        assertEquals(MappingBlocker.TestNeedsForwarding, test.state.value.blocker)
    }

    @Test
    fun theChosenDrawingIsRememberedPerController() {
        val first = PadLayoutController(layouts, scope, now)
        first.open("045e:02e0")
        first.set(PadLayout.SYMMETRIC)
        first.close()
        // Closed: there is no controller to remember a choice for.
        first.set(PadLayout.OFFSET)

        val again = PadLayoutController(layouts, scope, now)
        again.open("045e:02e0")
        assertEquals(PadLayout.SYMMETRIC, again.layout.value)
        again.open("054c:0ce6")
        assertEquals(PadLayout.OFFSET, again.layout.value)
    }

    @Test
    fun theScreenOpensOnTheControllersOwnDrawingBeforeItIsRead() {
        val pad = forwardedPad()
        layouts.setSymmetric(checkNotNull(pad.mappingKey).model().value, true)
        state.value = MirrorUiState(externalDevice = pad, devices = listOf(pad))
        val drawing = PadLayoutController(layouts, scope, now)
        val session = session(scope = CoroutineScope(StandardTestDispatcher()), drawing = drawing)

        session.open(1)

        assertTrue(state.value.setupShown)
        assertEquals(PadLayout.SYMMETRIC, drawing.layout.value)
    }

    private fun wizard() =
        MappingWizardController(
            profiles = graph.profileRepository,
            devices = graph.inputDeviceRepository,
            process = graph.processRepository,
            settings = graph.settingsRepository,
            runtime = graph.runtimeRepository,
            scope = scope,
            ioDispatcher = now,
            mainDispatcher = now,
        )

    /** Presses no one makes, recording what is asked of the daemon. */
    private class RecordedPresses : PressSource {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

        override fun beginCapture(
            kind: CaptureKind,
            player: Int,
        ) = true.also { calls += "beginCapture" }

        override fun endCapture(player: Int) = true.also { calls += "endCapture" }

        override fun beginMonitor(player: Int) = true.also { calls += "beginMonitor" }

        override fun endMonitor(player: Int) = true.also { calls += "endMonitor" }

        var pending = emptyList<CaptureResult>()

        override fun readCaptures(offset: Long) = CaptureRead(pending, offset).also { pending = emptyList() }

        override fun clearCaptures() = Unit
    }

    /** A built-in pad that can be read, counting what else is. */
    private class ReadableDevices : InputDeviceRepository {
        var layoutReads = 0
        var targetReads = 0

        override fun getConnectedControllers() = emptyList<ControllerDevice>()

        override fun targetTraits() = odinFallbackTraits().also { targetReads++ }

        override fun readNodeLayout(path: String) = padReading().layout.also { layoutReads++ }
    }

    /**
     * Setup on virtual time, with a controller that reads, so Press to Map reaches its steps. What the
     * session reads waits for [reading], and what Press to Map reads for [wizardReading].
     */
    private inner class Rig {
        val main = StandardTestDispatcher()
        val reading = StandardTestDispatcher()
        val wizardReading = StandardTestDispatcher()
        val rigScope = CoroutineScope(main + SupervisorJob())
        val presses = RecordedPresses()
        val devices = ReadableDevices()
        val pad = forwardedPad()
        val key = checkNotNull(pad.mappingKey)
        var padReads = 0
        var source: ProfileSource? = null
        var declared = padReading().layout
        val reads =
            SetupReads({ declared }) { _, _, _ ->
                padReads++
                padReading(source = source)
            }
        val wizard =
            MappingWizardController(
                profiles = graph.profileRepository,
                devices = devices,
                process = presses,
                settings = graph.settingsRepository,
                runtime = graph.runtimeRepository,
                scope = rigScope,
                ioDispatcher = wizardReading,
                mainDispatcher = main,
            )
        val test =
            ControllerTestController(
                devices = devices,
                process = presses,
                scope = rigScope,
                ioDispatcher = main,
                mainDispatcher = main,
                nowMs = { main.scheduler.currentTime },
            )
        val session = session(rigScope, wizard, test, io = reading, reads = reads)

        init {
            state.value = MirrorUiState(externalDevice = pad, docked = true)
        }

        /** Everything due now, without letting time pass, on whichever of the three is not [paused]. */
        fun settle(vararg paused: TestDispatcher) =
            repeat(20) {
                listOf(main, reading, wizardReading).filter { it !in paused }.forEach { it.scheduler.runCurrent() }
            }

        fun kept() = reads.ready(key, "/dev/input/event9", 1)

        fun open() {
            session.open(1)
            settle()
            assertNotNull(session.target)
            assertNotNull(kept())
            presses.calls.clear()
        }
    }

    private fun rig(block: Rig.() -> Unit) {
        val rig = Rig()
        try {
            rig.block()
        } finally {
            rig.rigScope.cancel()
            rig.settle()
        }
    }

    @Test
    fun pressToMapUsesWhatTheScreenAlreadyRead() =
        rig {
            open()
            assertEquals(1, padReads)

            session.mapControls()
            assertFalse(wizard.state.value.loading)
            settle()

            assertTrue(
                wizard.state.value.steps
                    .isNotEmpty(),
            )
            assertNull(wizard.state.value.blocker)
            assertTrue("beginCapture" in presses.calls)
            session.cancelMapping()
            settle()
            assertEquals(1, padReads)
            assertEquals(0, devices.layoutReads)
        }

    @Test
    fun closingOrSwitchingWhilePressToMapOpensLeavesItClosed() {
        for (leave in listOf<(ControllerSetupController) -> Unit>({ it.close() }, { it.open(2) })) {
            rig {
                open()
                session.mapControls()
                settle(wizardReading)
                assertFalse(wizard.state.value.open)

                leave(session)
                settle()

                assertFalse(wizard.state.value.open)
                assertFalse("beginCapture" in presses.calls)
            }
        }
    }

    @Test
    fun pressingPressToMapTwiceOpensItOnce() =
        rig {
            open()
            devices.targetReads = 0
            session.mapControls()
            session.mapControls()
            settle(wizardReading)
            session.mapControls()
            settle()

            assertTrue(wizard.state.value.open)
            assertEquals(1, devices.targetReads)
        }

    @Test
    fun noPressIsTakenUntilTheControllerIsKnownToBeTheOneRead() =
        rig {
            open()
            session.mapControls()
            settle(reading)
            assertTrue(
                wizard.state.value.steps
                    .isNotEmpty(),
            )
            assertFalse("beginCapture" in presses.calls)

            settle()
            assertTrue("beginCapture" in presses.calls)
        }

    @Test
    fun aControllerThatChangedModeIsReadAgainAndTheUserIsAskedToMapItAgain() =
        rig {
            open()
            declared = Layout(setOf(0x131), emptySet())

            session.mapControls()
            settle()

            assertEquals(2, padReads)
            assertFalse(wizard.state.value.open)
            assertFalse("beginCapture" in presses.calls)
            assertNotNull(session.target)
            assertTrue(state.value.setupShown)
            assertEquals(context.getString(R.string.mirror_controller_changed_map_again), test.state.value.message)
        }

    @Test
    fun aMappingBeingSavedIsNotThrownAwayByTheCheck() =
        rig {
            open()
            declared = Layout(setOf(0x131), emptySet())
            session.mapControls()
            settle(reading)
            wizard.finishLeavingRest()
            settle(wizardReading)
            assertTrue(wizard.state.value.saving)

            settle()

            assertTrue(wizard.state.value.saved)
            assertEquals(1, padReads)
        }

    @Test
    fun pressToMapOpensAgainRightAfterItIsCancelled() =
        rig {
            open()
            session.mapControls()
            settle(reading)
            session.cancelMapping()
            assertFalse(wizard.state.value.open)

            // The check of the first is still waiting.
            session.mapControls()
            settle(reading)

            assertTrue(wizard.state.value.open)
        }

    @Test
    fun theReadingIsForgottenWheneverItMayHaveChanged() {
        val builtIn =
            ControllerDevice("Retroid Pocket Controller", "/dev/input/event5", "builtin", 1, isInternal = true)
        val changes =
            mapOf<String, Rig.() -> Unit>(
                // At once, before the profiles are deleted.
                "reset" to { session.resetToDefault() },
                "disconnected" to { session.onControllers(listOf(builtIn), running = true) },
                "closed" to { session.close() },
            )
        changes.forEach { (name, change) ->
            rig {
                open()
                change()
                assertNull(name, kept())
                settle()
                assertNull(name, kept())
            }
        }
    }

    @Test
    fun savingAMappingForgetsTheReadingOnlyWhenItChangedThePadsProfile() {
        fun keptAfter(
            source: ProfileSource?,
            press: Boolean,
        ): Boolean {
            var kept = false
            rig {
                this.source = source
                open()
                session.mapControls()
                settle()
                if (press) {
                    presses.pending = listOf(true, false).map { CaptureResult.Press(axis = false, 0x130, 0, it) }
                    wizardReading.scheduler.advanceTimeBy(1_000)
                    settle()
                }
                assertEquals(press, wizard.state.value.wizard.changed)
                wizard.finishLeavingRest()
                settle()
                assertTrue(wizard.state.value.saved)
                session.mappingSaved()
                kept = kept() != null
            }
            return kept
        }

        assertFalse("a new profile", keptAfter(source = null, press = true))
        assertTrue("changed buttons only", keptAfter(source = ProfileSource.Firmware, press = true))
        assertTrue("nothing pressed", keptAfter(source = null, press = false))
    }

    @Test
    fun aControllerBackBeforeItWasReadIsReadAgain() =
        rig {
            val builtIn =
                ControllerDevice("Retroid Pocket Controller", "/dev/input/event5", "builtin", 1, isInternal = true)
            session.open(1)
            while (session.target == null) {
                reading.scheduler.runCurrent()
                main.scheduler.runCurrent()
            }
            assertEquals(0, padReads)

            session.onControllers(listOf(builtIn), running = true)
            session.onControllers(listOf(builtIn, pad), running = true)
            settle()

            assertNotNull(session.target)
            assertTrue(test.state.value.open)
            assertFalse(state.value.setupDisconnected)
            session.mapControls()
            settle()
            assertTrue(wizard.state.value.open)
        }

    @Test
    fun leavingTheAppDuringTestEndsMonitoringUntilItIsBack() =
        rig {
            open()
            session.setTesting(true)
            settle()
            assertEquals("beginMonitor", presses.calls.last())

            session.setShown(false)
            settle()
            assertEquals("endMonitor", presses.calls.last())
            main.scheduler.advanceTimeBy(60_000)
            settle()
            assertEquals("endMonitor", presses.calls.last())

            session.setShown(true)
            settle()
            assertEquals("beginMonitor", presses.calls.last())
        }

    @Test
    fun nothingMonitorsForTestAfterPressToMap() =
        rig {
            for (end in listOf<() -> Unit>({ session.cancelMapping() }, { session.mappingSaved() })) {
                open()
                session.mapControls()
                settle()
                end()
                settle()
                main.scheduler.advanceTimeBy(60_000)
                settle()
                assertFalse("beginMonitor" in presses.calls)
                session.close()
                settle()
            }
        }

    @Test
    fun navigationWaitsForTestToLetGoOfTheMonitor() =
        rig {
            open()
            session.setTesting(true)
            settle()
            session.setTesting(false)
            var released: String? = null
            rigScope.launch {
                session.awaitTestStopped()
                released = presses.calls.last()
            }
            settle()
            assertEquals("endMonitor", released)
        }

    @Test
    fun aModelsFaceButtonsStartWhereTheyWereLastRead() {
        val pad = forwardedPad()
        val model = checkNotNull(pad.mappingKey).model().value
        val link =
            FaceLink(
                sides = mapOf(GamepadRole.Y to FaceSide.TOP, GamepadRole.X to FaceSide.LEFT),
                profileOf = mapOf(GamepadRole.Y to GamepadRole.X, GamepadRole.X to GamepadRole.Y),
            )
        state.value = MirrorUiState(externalDevice = pad, devices = listOf(pad))
        val reads =
            SetupReads({ null }) { _, _, _ ->
                padReading().let { PadReading(link, it.meaning, it.layout, it.profile) }
            }
        session(reads = reads).open(1)
        assertEquals(link, state.value.setupFaceLink)
        assertEquals(link, layouts.faces(model))

        state.value = MirrorUiState(externalDevice = pad, devices = listOf(pad))
        session(scope = CoroutineScope(StandardTestDispatcher()), reads = reads).open(1)

        assertTrue(state.value.setupShown)
        assertEquals(link, state.value.setupFaceLink)
    }

    @Test
    fun pressToMapNeverShowsAWaitOnceTheControllerIsRead() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        val queued = StandardTestDispatcher()
        val wizard = wizard()
        val session =
            session(
                scope = CoroutineScope(queued),
                wizard = wizard,
                reads = SetupReads({ null }) { _, _, _ -> padReading() },
            )
        session.open(1)
        queued.scheduler.advanceUntilIdle()

        session.mapControls()

        assertFalse(wizard.state.value.loading)
    }
}
