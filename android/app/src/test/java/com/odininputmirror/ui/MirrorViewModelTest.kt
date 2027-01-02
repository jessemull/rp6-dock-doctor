package com.odininputmirror.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadBattery
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.profile.LocalPadCapture
import com.odininputmirror.ui.profile.AndroidPadInput
import com.odininputmirror.ui.profile.PadMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MirrorViewModelTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val store = ViewModelStore()

    // Not answering, so the view model only reacts to what a test calls.
    private var service = PrivilegedServiceStatus.Unresponsive

    @Before
    fun installMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        store.clear()
        scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun viewModel(
        setHomeAsBack: (Boolean) -> Unit = {},
        setSelectL1Back: (Boolean) -> Unit = {},
        setDockController: (DockController) -> Unit = {},
        setSetupCompleted: (Boolean) -> Unit = {},
        resetProduct: () -> PrivilegedResult<Unit> = { PrivilegedResult.Ok(Unit) },
    ): MirrorViewModel {
        val deps =
            MirrorDependencies(
                privilegedStatus = { service },
                setHomeAsBack = setHomeAsBack,
                setSelectR1Home = {},
                setSelectL1Back = setSelectL1Back,
                setVirtualMouse = {},
                setDockController = setDockController,
                setManualInternalController = { _, _ -> },
                setSetupCompleted = setSetupCompleted,
                resetProduct = resetProduct,
            )
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    MirrorViewModel(context, graph, dispatcher, deps) as T
            }
        return ViewModelProvider(store, factory)[MirrorViewModel::class.java].also { scheduler.runCurrent() }
    }

    private fun status() = graph.getMirrorStatus(running = false)

    @Test
    fun openingTheAppReadsTheControllersOnlyWhenNoTickDoes() {
        val vm = viewModel()
        vm.applyStatus(status().copy(docked = true), emptyList())

        vm.onResume()
        scheduler.advanceTimeBy(1_000)
        // The tick the app woke, which found nothing new.
        MirrorStateStore.publish(emptyList(), status())
        scheduler.advanceTimeBy(10_000)
        scheduler.runCurrent()
        assertTrue("read the controllers a second time", vm.state.value.docked)

        vm.onResume()
        scheduler.advanceTimeBy(2_000)
        assertTrue("did not wait for the tick", vm.state.value.docked)
        scheduler.advanceTimeBy(2_000)
        scheduler.runCurrent()
        assertFalse("never read the controllers itself", vm.state.value.docked)
    }

    @Test
    fun applyStatusShowsWhatTheSupervisorSaysIncludingAClearedSwitch() {
        val vm = viewModel()
        val view =
            SupervisorView(
                padMode = PadMode.Pending,
                inDockSession = true,
                sessionChoice = DockController.BuiltIn,
                daemonIncompatible = true,
                startFailed = true,
            )
        vm.applyStatus(status().copy(running = true, docked = true, supervisor = view), emptyList())
        with(vm.state.value) {
            assertTrue(enabled)
            assertTrue(docked)
            assertTrue(inDockSession)
            assertTrue(daemonIncompatible)
            assertTrue(startFailed)
            assertEquals(PadMode.Pending, padMode)
            assertEquals(DockController.BuiltIn, sessionChoice)
        }

        // A read with no supervisor view keeps the last answer; a view with no switch clears it.
        vm.applyStatus(status(), emptyList())
        assertEquals(DockController.BuiltIn, vm.state.value.sessionChoice)
        vm.applyStatus(status().copy(supervisor = SupervisorView(PadMode.Handheld)), emptyList())
        assertNull(vm.state.value.sessionChoice)
    }

    @Test
    fun theSelectL1SwitchShowsAtOnceAndIsStored() {
        val written = mutableListOf<Boolean>()
        val vm = viewModel(setSelectL1Back = { written += it })

        vm.toggleSelectL1Back(false)
        assertFalse(vm.state.value.selectL1Back)
        scheduler.runCurrent()

        assertEquals(listOf(false), written)
    }

    @Test
    fun applyStatusShowsTheStoredSelectL1Switch() {
        val vm = viewModel()

        vm.applyStatus(status().copy(selectL1Back = false), emptyList())
        assertFalse(vm.state.value.selectL1Back)
        vm.applyStatus(status().copy(selectL1Back = true), emptyList())
        assertTrue(vm.state.value.selectL1Back)
    }

    @Test
    fun applyStatusShowsTheStoredSelectR1Switch() {
        val vm = viewModel()

        vm.applyStatus(status().copy(selectR1Home = false), emptyList())
        assertFalse(vm.state.value.selectR1Home)
        vm.applyStatus(status().copy(selectR1Home = true), emptyList())
        assertTrue(vm.state.value.selectR1Home)
    }

    @Test
    fun aToggleThatCannotBeSavedGoesBack() {
        val vm = viewModel(setHomeAsBack = { error("disk full") })

        vm.toggleHomeAsBack(true)
        assertTrue(vm.state.value.homeAsBack)
        scheduler.runCurrent()

        assertFalse(vm.state.value.homeAsBack)
        assertEquals(context.getString(R.string.settings_result_could_not_save_that_setting), vm.state.value.message)
    }

    @Test
    fun aSecondChoiceIsIgnoredWhileTheFirstIsBeingStored() {
        val stored = mutableListOf<DockController>()
        val vm = viewModel(setDockController = { stored += it })

        vm.setDockController(DockController.BuiltIn)
        vm.setDockController(DockController.External)
        scheduler.runCurrent()

        assertEquals(listOf(DockController.BuiltIn), stored)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun aResetThatThrowsIsSaidInTheDialogToo() {
        val vm = viewModel(resetProduct = { error("disk full") })

        vm.resetTooNewSettings()
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.message)
        assertEquals(
            RuntimeEnvironment.getApplication().getString(R.string.mirror_could_not_reset_the_settings),
            vm.state.value.settingsResetError,
        )
    }

    @Test
    fun aResetThatFailsSaysWhyAndStopsBeingBusy() {
        val vm =
            viewModel(resetProduct = { PrivilegedResult.Failed(PrivilegedError.ResetBlocked(RestoreStep.DockExtras)) })

        vm.resetTooNewSettings()
        assertTrue(vm.state.value.busy)
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        // In the dialog's own field: a snackbar would show behind it.
        assertNull(vm.state.value.message)
        assertTrue(
            vm.state.value.settingsResetError
                .orEmpty()
                .startsWith("Dock Extras"),
        )

        vm.resetTooNewSettings()
        assertNull(vm.state.value.settingsResetError)
    }

    @Test
    fun skippingSetupThatCannotBeStoredStaysInSetup() {
        val vm = viewModel(setSetupCompleted = { error("disk full") })
        var left = false

        vm.markSetupDone { left = true }
        scheduler.runCurrent()

        assertFalse(left)
        assertEquals(context.getString(R.string.setup_wizard_could_not_save_try_again), vm.state.value.setupSaveError)
    }

    @Test
    fun aServiceThatComesBackClearsTheUnsupportedNotice() {
        val vm = viewModel()
        assertTrue(vm.state.value.unsupported)

        service = PrivilegedServiceStatus.Available
        scheduler.advanceTimeBy(6_000)
        scheduler.runCurrent()

        assertFalse(vm.state.value.unsupported)
    }

    @Test
    fun anUndockedSessionDoesNotOutliveTheViewModel() {
        viewModel()
        AndroidPadInput.active = AndroidPadInput(LocalPadCapture(), PadMatch("Pad", 0, 0))

        store.clear()

        assertNull(AndroidPadInput.active)
    }

    @Test
    fun aRenamedPadIsShownByItsNewNameAtOnce() {
        val viewModel = viewModel()
        val builtIn = ControllerDevice("Built-in", "/dev/input/event5", "b", 1, isInternal = true)
        val pad = ControllerDevice("Xbox", "/dev/input/event9", "x", 2, stableId = "uniq/a")
        viewModel.applyStatus(status(), listOf(builtIn, pad))

        viewModel.padNames.rename(RenameTarget("uniq/a", "Xbox", "Xbox"), "Blue")
        scheduler.runCurrent()

        val state = viewModel.state.value
        assertEquals(listOf("Blue"), state.dockPads.map { it.name })
        // Matching still goes by the name the pad reports.
        assertEquals("Xbox", state.externalDevice?.name)
    }

    @Test
    fun aBatteryLevelShowsOnItsPlayerAsSoonAsItIsRead() {
        val vm = viewModel()
        val pad = ControllerDevice("Pad", "/dev/input/event9", "pad", 2, stableId = "uniq/two")
        vm.applyStatus(status().copy(controllerSlotIds = listOf("", "uniq/two", "", "")), listOf(pad))

        MirrorStateStore.publishBatteries(mapOf("uniq/two" to PadBattery(60)))
        scheduler.runCurrent()
        assertEquals(listOf(DockPlayer(2, "Pad", battery = PadBattery(60))), vm.state.value.dockPads)

        MirrorStateStore.publishBatteries(emptyMap())
        scheduler.runCurrent()
        assertEquals(listOf(DockPlayer(2, "Pad")), vm.state.value.dockPads)
    }

    @Test
    fun applyStatusListsTheConnectedPadsByPlayer() {
        val vm = viewModel()
        val pad = ControllerDevice("Pad", "/dev/input/event9", "pad", 2, stableId = "uniq/two")

        vm.applyStatus(status().copy(controllerSlotIds = listOf("", "uniq/two", "", "")), listOf(pad))

        assertEquals(listOf(DockPlayer(2, "Pad")), vm.state.value.dockPads)
    }
}
