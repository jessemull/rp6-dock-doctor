package com.odininputmirror.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Every switch and picker: what is stored, and what the screen shows when storing fails. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MirrorViewModelSettingsTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val store = ViewModelStore()
    private val written = mutableListOf<String>()
    private var failWrites = false
    private val pad = ControllerDevice("Handheld", "/dev/input/event5", "guid", 1, stableId = "uniq/a")

    @Before
    fun installMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        store.clear()
        scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun write(what: String) {
        check(!failWrites) { "disk full" }
        written += what
    }

    private fun viewModel(): MirrorViewModel {
        val deps =
            MirrorDependencies(
                privilegedStatus = { PrivilegedServiceStatus.Unresponsive },
                setHomeAsBack = { write("home $it") },
                setComboHoldKillApp = { write("combo $it") },
                setVirtualMouse = { write("mouse $it") },
                setSelectL1Back = { write("l1 $it") },
                setDockController = { write("dock $it") },
                setManualInternalController = { guid, id -> write("internal $guid $id") },
                setSetupCompleted = {},
                resetProduct = { PrivilegedResult.Ok(Unit) },
            )
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    MirrorViewModel(context, graph, dispatcher, deps) as T
            }
        return ViewModelProvider(store, factory)[MirrorViewModel::class.java].also { scheduler.runCurrent() }
    }

    private val couldNotSave get() = context.getString(R.string.settings_result_could_not_save_that_setting)

    @Test
    fun eachSwitchIsStored() {
        val vm = viewModel()

        vm.toggleHomeAsBack(true)
        vm.toggleComboHoldKillApp(true)
        vm.toggleVirtualMouse(true)
        vm.selectInternalController(pad)
        scheduler.runCurrent()

        assertEquals(setOf("home true", "combo true", "mouse true", "internal guid uniq/a"), written.toSet())
        assertFalse(vm.state.value.busy)

        vm.selectInternalController(null)
        scheduler.runCurrent()
        assertEquals("internal null null", written.last())
    }

    @Test
    fun aSwitchThatCannotBeStoredGoesBackAndSaysSo() {
        val vm = viewModel()
        val before = vm.state.value
        failWrites = true

        vm.toggleHomeAsBack(!before.homeAsBack)
        vm.toggleComboHoldKillApp(!before.comboHoldKillApp)
        vm.toggleVirtualMouse(!before.virtualMouse)
        scheduler.runCurrent()

        with(vm.state.value) {
            assertEquals(before.homeAsBack, homeAsBack)
            assertEquals(before.comboHoldKillApp, comboHoldKillApp)
            assertEquals(before.virtualMouse, virtualMouse)
            assertEquals(couldNotSave, message)
        }
    }

    @Test
    fun aPickerThatCannotBeStoredKeepsTheOldChoice() {
        val vm = viewModel()
        failWrites = true

        vm.selectInternalController(pad)
        scheduler.runCurrent()
        assertNull(vm.state.value.manualInternalGuid)
        assertEquals(couldNotSave, vm.state.value.message)
        assertFalse(vm.state.value.busy)

        val previous = vm.state.value.dockController
        vm.setDockController(DockController.entries.first { it != previous })
        scheduler.runCurrent()
        assertEquals(previous, vm.state.value.dockController)
        assertFalse(vm.state.value.busy)
    }
}
