package com.odininputmirror.ui

import android.app.Application
import android.content.Context
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadLayouts
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.profile.Layout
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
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

@RunWith(RobolectricTestRunner::class)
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
        val session = session()
        session.open(1)
        session.resetToDefault()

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

    @Test
    fun pressToMapUsesWhatTheScreenAlreadyRead() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        var read = 0
        val reads =
            SetupReads({ null }) { _, _, _ ->
                read++
                padReading()
            }
        val wizard = wizard()
        val session = session(wizard = wizard, reads = reads)
        session.open(1)
        assertEquals(1, read)

        session.mapControls()

        assertTrue(wizard.state.value.open)
        assertFalse(wizard.state.value.loading)
        assertEquals(1, read)
        session.cancelMapping()
        assertEquals(1, read)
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

    @Test
    fun aControllerThatChangedModeUnderTheScreenIsReadAgain() {
        state.value = MirrorUiState(externalDevice = forwardedPad())
        var read = 0
        val reads =
            SetupReads({ Layout(setOf(0x131), emptySet()) }) { _, _, _ ->
                read++
                padReading()
            }
        val wizard = wizard()
        val session = session(wizard = wizard, reads = reads)
        session.open(1)

        session.mapControls()

        assertEquals(2, read)
        assertFalse(wizard.state.value.open)
        assertTrue(state.value.setupShown)
    }

    @Test
    fun layoutsAreReadOncePerChangeOfControllers() {
        var forgotten = 0
        var reads = 0
        val devices =
            object : InputDeviceRepository {
                override fun getConnectedControllers() = emptyList<ControllerDevice>()

                override fun forgetLayouts() {
                    forgotten++
                }

                override fun targetTraits() = null.also { reads++ }
            }
        val prefetch = LayoutPrefetch(devices, scope, now)
        val pad = ControllerDevice("Pad", "/dev/input/event9", "guid", 1)

        prefetch.onControllers(listOf(pad), null)
        prefetch.onControllers(listOf(pad), null)
        prefetch.onControllers(listOf(pad), "another-built-in")

        assertEquals(2, forgotten)
        assertEquals(2, reads)
    }
}
