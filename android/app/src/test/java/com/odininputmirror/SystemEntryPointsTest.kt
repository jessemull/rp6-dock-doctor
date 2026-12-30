package com.odininputmirror

import android.app.Application
import android.content.Intent
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** What Android itself calls: the boot and update broadcasts, the tile and the service. */
@RunWith(RobolectricTestRunner::class)
class SystemEntryPointsTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Before
    fun forgetEarlierStarts() {
        shadowOf(context).clearStartedServices()
    }

    private fun startedService() = shadowOf(context).nextStartedService

    @Test
    fun bootAndUpdateStartTheSupervisorAndNothingElseDoes() {
        val receiver = InputMirrorBootReceiver()
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            receiver.onReceive(context, Intent(action))
            assertEquals(InputMirrorSupervisorService::class.java.name, startedService().component?.className)
        }

        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))

        assertNull(startedService())
    }

    @Test
    fun aTileTapDuringADockAsksForTheOtherController() {
        MirrorStateStore.publish(devices = emptyList(), status = docked(DockController.External))
        val tile = Robolectric.buildService(Rp6DockDoctorTileService::class.java).create().get()

        tile.onClick()

        val started = startedService()
        assertEquals(InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE, started.action)
        assertEquals(DockController.BuiltIn, InputMirrorSupervisorIntents.sessionChoiceOf(started))
    }

    @Test
    fun aTileTapOutsideADockDoesNothing() {
        val undocked = docked(DockController.External).copy(docked = false, supervisor = null)
        MirrorStateStore.publish(devices = emptyList(), status = undocked)
        val tile = Robolectric.buildService(Rp6DockDoctorTileService::class.java).create().get()

        tile.onClick()

        assertNull(startedService())
    }

    @Test
    fun theSupervisorEntersTheForegroundAsItIsCreated() {
        val controller = Robolectric.buildService(InputMirrorSupervisorService::class.java).create()

        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)

        controller.destroy()
    }

    private fun docked(choice: DockController) =
        MirrorStatus(
            running = true,
            expectedRunning = true,
            source = null,
            target = null,
            sourceGuid = null,
            targetGuid = null,
            homeAsBack = false,
            comboHoldKillApp = false,
            virtualMouse = false,
            selectL1Back = false,
            dockController = choice,
            docked = true,
            manualInternalGuid = null,
            supervisor = SupervisorView(PadMode.TvPad, inDockSession = true),
        )
}
