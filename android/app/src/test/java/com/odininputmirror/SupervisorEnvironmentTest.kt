package com.odininputmirror

import android.bluetooth.BluetoothManager
import android.content.Context
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.supervisor.MirrorStartAnnouncer
import com.odininputmirror.domain.supervisor.SupervisorState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/** That the service hands the supervisor's calls to the parts of the app they are meant for. */
@RunWith(RobolectricTestRunner::class)
class SupervisorEnvironmentTest {
    private val controller = Robolectric.buildService(InputMirrorSupervisorService::class.java)
    private val graph = RuntimeEnvironment.getApplication().appGraph
    private lateinit var env: InputMirrorSupervisorService.Environment

    @Before
    fun create() {
        env = controller.create().get().Environment()
    }

    @After
    fun destroy() {
        controller.destroy()
    }

    @Test
    fun settingsRuntimeAndTheLockComeFromTheSharedGraph() {
        graph.settingsRepository.setMasterEnabled(false)

        assertEquals(false, env.settings().masterEnabled)
        assertEquals(graph.settingsRepository.isSchemaSupported(), env.isSchemaSupported())
        assertEquals(graph.runtimeRepository.getRuntime(), env.runtime())
        val before = env.resetGeneration()
        graph.daemonLock.withLock { graph.daemonLock.markReset() }
        assertEquals(before + 1, env.resetGeneration())
    }

    @Test
    fun theKeptSwitchIsTheGraphs() {
        env.savedSessionChoice = DockController.BuiltIn
        assertEquals(DockController.BuiltIn, graph.sessionChoices.choice)

        graph.sessionChoices.choice = null
        assertNull(env.savedSessionChoice)
    }

    @Test
    fun aProblemStateIsPublishedUntilTheNextGoodOne() {
        env.showState(SupervisorState.Error)
        assertEquals(R.string.notification_forwarding_error_open_the_app, MirrorStateStore.problem.value)

        env.showState(SupervisorState.Active)
        assertNull(MirrorStateStore.problem.value)

        env.showState(SupervisorState.MirrorStartFailed)
        controller.destroy()
        assertNull(MirrorStateStore.problem.value)
    }

    @Test
    fun aPublishReachesTheScreensAndTheTile() {
        val view = SupervisorView(PadMode.TvPad, inDockSession = true, sessionChoice = DockController.BuiltIn)
        val pad = ControllerDevice("8BitDo Pro 2", "/dev/input/event9", "pad", 2)

        env.publish(docked = true, devices = listOf(pad), mirrorRunning = false, supervisor = view)

        val snapshot = checkNotNull(MirrorStateStore.snapshot.value)
        assertEquals(listOf(pad), snapshot.devices)
        assertEquals(true, snapshot.status.docked)
        assertEquals(view, snapshot.status.supervisor)
    }

    @Test
    fun aFailedBluetoothRestartIsPublishedUntilTheServiceGoes() {
        val context = RuntimeEnvironment.getApplication()
        context
            .getSharedPreferences("known_bt_pads", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("pending_enable", true)
            .commit()
        shadowOf(context.getSystemService(BluetoothManager::class.java).adapter).setEnabled(false)

        env.finishPendingBluetoothEnable()
        assertEquals(true, MirrorStateStore.bluetoothRestartFailed.value)

        controller.destroy()
        assertEquals(false, MirrorStateStore.bluetoothRestartFailed.value)
    }

    @Test
    fun extrasProblemsArePublishedUntilTheServiceGoes() {
        // No pack is shipped for the test device, which is a problem of its own.
        env.reconcileExtras(sessionActive = false, settings = MirrorSettings(), nowMs = 0L) { false }
        assertEquals(false, MirrorStateStore.extrasProblems.value.isEmpty())

        controller.destroy()
        assertEquals(true, MirrorStateStore.extrasProblems.value.isEmpty())
    }

    @Test
    fun noticesAreShownAsToasts() {
        val context = RuntimeEnvironment.getApplication()
        ShadowToast.reset()

        env.announce(MirrorStartAnnouncer.Notice.On)
        shadowOf(context.mainLooper).idle()
        assertEquals(context.getString(R.string.mirror_on_notice), ShadowToast.getTextOfLatestToast())

        env.announceNoPad()
        shadowOf(context.mainLooper).idle()
        assertEquals(context.getString(R.string.no_pad_while_docked), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun withNothingToDoThereIsNoTableAndNoAppToReopen() {
        assertEquals(emptyMap<Int, Any>(), env.extraMappingsFor(emptyList(), emptyList()))
        assertEquals(true, env.mappingFor(emptyList(), null).bindings.isEmpty())
        assertNull(env.pendingReopen)
    }
}
