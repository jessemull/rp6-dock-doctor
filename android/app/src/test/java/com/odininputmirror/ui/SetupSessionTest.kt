package com.odininputmirror.ui

import android.app.Application
import android.content.Context
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadLayouts
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.ui.profile.ControllerTestController
import com.odininputmirror.ui.profile.MappingWizardController
import com.odininputmirror.ui.profile.PadLayout
import com.odininputmirror.ui.profile.PadLayoutController
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.profile.RawNavigator
import com.odininputmirror.ui.profile.RemapController
import com.odininputmirror.ui.profile.SetupNavigation
import com.odininputmirror.ui.profile.UndockedSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SetupSessionTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)
    private val now = Dispatchers.Unconfined
    private val scope = CoroutineScope(now)
    private val layouts = PadLayouts(context.getSharedPreferences("layouts-test", Context.MODE_PRIVATE))
    private val state = MutableStateFlow(MirrorUiState())

    private fun session(): ControllerSetupController {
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
            io = now,
            scope = scope,
            state = state,
            undocked = undocked,
            mappingWizard =
                MappingWizardController(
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
                ControllerTestController(
                    devices = graph.inputDeviceRepository,
                    process = process,
                    scope = scope,
                    meaningFor = { _, _, _ -> null },
                    ioDispatcher = now,
                    mainDispatcher = now,
                ),
            padLayout = PadLayoutController(layouts, scope, now),
            navigation =
                SetupNavigation(RawNavigator(process, RawNavGate.shared, scope, now), { true }, {}) { null },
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
        session().resetToDefault()

        assertEquals(Remaps(), graph.profileRepository.remaps(pad))
        assertEquals(swapped, graph.profileRepository.remaps(twin))
    }

    @Test
    fun theChosenDrawingIsRememberedPerController() {
        val first = PadLayoutController(layouts, scope, now)
        kotlinx.coroutines.runBlocking { first.open("045e:02e0") }
        first.set(PadLayout.SYMMETRIC)
        first.close()
        // Closed: there is no controller to remember a choice for.
        first.set(PadLayout.OFFSET)

        val again = PadLayoutController(layouts, scope, now)
        kotlinx.coroutines.runBlocking { again.open("045e:02e0") }
        assertEquals(PadLayout.SYMMETRIC, again.layout.value)
        kotlinx.coroutines.runBlocking { again.open("054c:0ce6") }
        assertEquals(PadLayout.OFFSET, again.layout.value)
    }

    @Test
    fun layoutsAreReadOncePerChangeOfControllers() {
        var forgotten = 0
        val read = mutableListOf<String>()
        val devices =
            object : InputDeviceRepository {
                override fun getConnectedControllers() = emptyList<ControllerDevice>()

                override fun forgetLayouts() {
                    forgotten++
                }

                override fun readNodeLayout(path: String) = null.also { read += path }
            }
        val prefetch = LayoutPrefetch(devices, scope, now)
        val pad = ControllerDevice("Pad", "/dev/input/event9", "guid", 1)

        prefetch.onControllers(listOf(pad), null)
        prefetch.onControllers(listOf(pad), null)
        prefetch.onControllers(listOf(pad), "another-built-in")

        assertEquals(2, forgotten)
        assertEquals(listOf("/dev/input/event9", "/dev/input/event9"), read)
    }
}
