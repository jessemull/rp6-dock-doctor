package com.odininputmirror

import android.service.quicksettings.Tile
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.supervisor.SupervisorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SessionChoiceEntryPointsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun theSessionChoiceIntentCarriesItsChoice() {
        for (choice in DockController.values()) {
            val intent = InputMirrorSupervisorIntents.sessionChoiceIntent(context, choice)

            assertEquals(InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE, intent.action)
            assertEquals(choice, InputMirrorSupervisorIntents.sessionChoiceOf(intent))
        }
    }

    @Test
    fun anUnknownChoiceIsIgnored() {
        val intent =
            InputMirrorSupervisorIntents
                .supervisorIntent(context, InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE)
                .putExtra(InputMirrorSupervisorIntents.EXTRA_CHOICE, "TvPad")

        assertNull(InputMirrorSupervisorIntents.sessionChoiceOf(intent))
    }

    @Test
    fun theTileIsUnavailableWhenOffOrNotDocked() {
        assertEquals(
            TileState(Tile.STATE_UNAVAILABLE, R.string.tile_master_off),
            tileState(status(masterEnabled = false, view = SupervisorView(PadMode.Handheld))),
        )
        assertEquals(
            TileState(Tile.STATE_UNAVAILABLE, R.string.tile_not_docked),
            tileState(status(view = SupervisorView(PadMode.Handheld, inDockSession = false))),
        )
        assertEquals(TileState(Tile.STATE_UNAVAILABLE, R.string.tile_not_docked), tileState(null))
    }

    @Test
    fun theTileShowsWhatThisDockPlaysWith() {
        assertEquals(
            TileState(Tile.STATE_ACTIVE, R.string.mode_tv_pad, DockController.External),
            tileState(status(view = SupervisorView(PadMode.TvPad, inDockSession = true))),
        )
        assertEquals(
            TileState(Tile.STATE_ACTIVE, R.string.mode_pending, DockController.External),
            tileState(status(view = SupervisorView(PadMode.Pending, inDockSession = true))),
        )
        assertEquals(
            TileState(Tile.STATE_INACTIVE, R.string.mode_handheld, DockController.BuiltIn),
            tileState(
                status(
                    view =
                        SupervisorView(
                            PadMode.Handheld,
                            inDockSession = true,
                            sessionChoice = DockController.BuiltIn,
                        ),
                ),
            ),
        )
        assertEquals(
            TileState(Tile.STATE_INACTIVE, R.string.mode_handheld, DockController.BuiltIn),
            tileState(
                status(
                    controller = DockController.BuiltIn,
                    view = SupervisorView(PadMode.Handheld, inDockSession = true),
                ),
            ),
        )
    }

    @Test
    fun aProblemTheNotificationReportsShowsOnTheTile() {
        val view = status(view = SupervisorView(PadMode.TvPad, inDockSession = true))
        val problem = R.string.notification_forwarding_error_open_the_app

        assertEquals(
            TileState(Tile.STATE_INACTIVE, problem, DockController.External),
            tileState(view, problem),
        )
        assertEquals(TileState(Tile.STATE_UNAVAILABLE, problem), tileState(null, problem))
    }

    @Test
    fun onlyTheNotificationsProblemStatesArePublishedAsProblems() {
        val problems =
            SupervisorState.values().associateWith(::problemTextFor).filterValues { it != null }

        assertEquals(
            mapOf(
                SupervisorState.Error to R.string.notification_forwarding_error_open_the_app,
                SupervisorState.MirrorStartFailed to R.string.notification_could_not_start_forwarding_reconnect,
                SupervisorState.DaemonIncompatible to R.string.notification_forwarding_is_off_this_build,
                SupervisorState.SettingsTooNew to R.string.notification_forwarding_is_off_settings_are,
            ),
            problems,
        )
    }

    private fun status(
        masterEnabled: Boolean = true,
        controller: DockController = DockController.External,
        view: SupervisorView?,
    ) = MirrorStatus(
        running = false,
        expectedRunning = false,
        source = null,
        target = null,
        sourceGuid = null,
        targetGuid = null,
        homeAsBack = false,
        comboHoldKillApp = false,
        virtualMouse = false,
        selectL3Back = false,
        dockController = controller,
        docked = view?.inDockSession == true,
        manualInternalGuid = null,
        masterEnabled = masterEnabled,
        supervisor = view,
    )
}
