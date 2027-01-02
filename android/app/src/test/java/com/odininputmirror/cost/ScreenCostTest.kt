package com.odininputmirror.cost

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.cost.FakeHandheld.Companion.KERNEL_LIST
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.forgetPublishedState
import com.odininputmirror.ui.ControllersViewModel
import com.odininputmirror.ui.MirrorViewModel
import com.odininputmirror.ui.PadFaceKeys
import com.odininputmirror.ui.playsAs
import com.odininputmirror.ui.profile.PadMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The root commands each screen action waits for, exactly, with one controller and with four; see
 * [SupervisorCostTest] for how to change a number.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreenCostTest(
    private val pads: Int,
) {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val handheld = FakeHandheld(context, pads)
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val store = ViewModelStore()
    private val nothing = emptyMap<String, Int>()
    private val lists = mapOf(KERNEL_LIST to 1)

    @Before
    fun setUp() {
        forgetPublishedState()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        store.clear()
        settle { true }
        Dispatchers.resetMain()
        forgetPublishedState()
    }

    // Press to Map and Test read on real background threads, so [done] is waited for in real time.
    private fun settle(done: () -> Boolean) {
        val deadline = System.nanoTime() + WAIT_NS
        do {
            check(System.nanoTime() < deadline) { "the action did not finish" }
            step()
        } while (!done())
        repeat(SETTLE_STEPS) { step() }
    }

    private fun step() {
        scheduler.advanceTimeBy(STEP_MS)
        scheduler.runCurrent()
        Thread.sleep(1)
    }

    private fun after(
        done: () -> Boolean = { true },
        action: () -> Unit,
    ) = handheld.cost {
        action()
        settle(done)
    }

    private inline fun <reified T : ViewModel> model(crossinline make: () -> T): T {
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
            }
        return ViewModelProvider(store, factory)[T::class.java]
    }

    private fun openApp() =
        model { MirrorViewModel(context, handheld.graph, dispatcher) }
            .also { vm ->
                settle {
                    vm.state.value.devices
                        .isNotEmpty()
                }
            }

    private fun MirrorViewModel.openMap(player: Int = 1) =
        after({ controllerTest.state.value.open && state.value.setupPlayer == player }) { openControllerSetup(player) }

    private fun forward() {
        handheld.graph.startMirror(
            MirrorStartRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event7",
                homeAsBack = false,
                selectR1Home = false,
                extraPads =
                    (2..pads).map {
                        ExtraPadSlot(it, "/dev/input/event${8 + it}", sourceStableId = handheld.slotIds[it - 1])
                    },
            ),
        )
        handheld.beat()
    }

    @Test
    fun openingTheApp() {
        val cost = after { model { MirrorViewModel(context, handheld.graph, dispatcher) } }

        assertEquals(lists, cost)
    }

    @Test
    fun comingBackToTheApp() {
        val vm = openApp()

        // The supervisor's next tick reads them for the screen.
        assertEquals(nothing, after { vm.onResume() })
        assertEquals(nothing, after { vm.faceKeys.load(PadFaceKeys()) })
    }

    @Test
    fun theControllersTabUsesWhatIsAlreadyKnown() {
        MirrorStateStore.publish(handheld.graph.getConnectedDevices(), handheld.graph.getMirrorStatus())

        assertEquals(nothing, after { model { ControllersViewModel(context, handheld.graph, dispatcher) } })
    }

    @Test
    fun mappingUndocked() {
        val vm = openApp()

        assertEquals(lists, vm.openMap())
        mappingFromTheOpenScreen(vm)
        // A controller is read again each time its screen opens, since it may have changed mode.
        after { vm.closeControllerSetup() }
        assertEquals(lists, vm.openMap())
        if (pads > 1) assertEquals(lists, vm.openMap(player = 2))
    }

    @Test
    fun mappingWhilePlaying() {
        forward()
        val vm = openApp()

        assertEquals(mapOf(KERNEL_LIST to 1), vm.openMap())
        mappingFromTheOpenScreen(vm)
        if (pads > 1) assertEquals(mapOf(KERNEL_LIST to 1), vm.openMap(player = 2))
    }

    @Test
    fun whatAPlayerPlaysAsComesFromWhatIsAlreadyKnown() {
        assertNull("not playing", playsAs(1, handheld.graph))
        forward()
        handheld.graph.getConnectedDevices()

        var player1: PadMatch? = null
        assertEquals(nothing, after { player1 = playsAs(1, handheld.graph) })
        assertEquals(PadMatch("Retroid Pocket Controller", 0x2022, 0x3001, "descriptor-7"), player1)
        assertEquals(PadMatch("Dock Pad 2", 0x2323, 3), playsAs(2, handheld.graph))
    }

    private fun mappingFromTheOpenScreen(vm: MirrorViewModel) {
        assertEquals(nothing, after { vm.setTesting(true) })
        assertEquals(nothing, after { vm.setTesting(false) })
        // The one read that confirms the controller is still the one on screen; the steps do not wait for it.
        assertEquals(mapOf(KERNEL_LIST to 1), after({ vm.mappingWizard.state.value.open }) { vm.mapControls() })
        assertEquals(nothing, after { vm.cancelMapping() })
        assertEquals(nothing, after { vm.resetToDefault() })
        assertTrue(vm.state.value.setupShown)
    }

    companion object {
        private const val WAIT_NS = 10_000_000_000L
        private const val STEP_MS = 50L
        private const val SETTLE_STEPS = 40

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "controllers: {0}")
        fun pads() = listOf(arrayOf<Any>(1), arrayOf<Any>(4))
    }
}
