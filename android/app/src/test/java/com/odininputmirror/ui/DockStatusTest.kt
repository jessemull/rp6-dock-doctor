package com.odininputmirror.ui

import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import org.junit.Assert.assertEquals
import org.junit.Test

class DockStatusTest {
    private val builtIn =
        ControllerDevice("Retroid Pocket Controller", "/dev/input/event5", "builtin", 1, isInternal = true)
    private val pad = ControllerDevice("8BitDo Pro 2", "/dev/input/event9", "pad", 2)
    private val ready = MirrorUiState(loading = false, localDevice = builtIn, externalDevice = pad)

    private fun status(
        mirror: MirrorUiState,
        master: Boolean = true,
    ) = dockStatus(mirror, master)

    @Test
    fun playersTwoToFourBesideTheRetroidsControlsAreNotReportedAsAMissingController() {
        val beside =
            status(
                ready.copy(
                    docked = true,
                    dockController = DockController.BuiltIn,
                    enabled = true,
                    playersTwoToFourOnly = true,
                    dockPads = listOf(DockPlayer(2, "8BitDo Pro 2")),
                ),
            )

        assertEquals(R.string.dock_overall_retroid_controls, beside.headline)
        assertEquals(R.string.dock_on, beside.forwarding.label)
        assertEquals(R.string.dock_controller_connected, beside.controller.label)
    }

    @Test
    fun aProblemTheNotificationReportsReplacesTheLastReading() {
        val problem = R.string.notification_forwarding_error_open_the_app
        for (mirror in listOf(ready.copy(docked = true, enabled = true), MirrorUiState(loading = true))) {
            val status = status(mirror.copy(problem = problem))

            assertEquals(R.string.dock_overall_problem, status.headline)
            assertEquals(problem, status.summary)
            assertEquals(StatusTone.Bad, status.tone)
        }
    }

    @Test
    fun undockedIsReadyAndNeutral() {
        val status = status(ready)
        assertEquals(R.string.dock_overall_ready, status.headline)
        assertEquals(StatusTone.Off, status.tone)
        assertEquals(R.string.dock_undocked, status.display.label)
        assertEquals(R.string.dock_standby, status.forwarding.label)
    }

    @Test
    fun forwardingNamesTheController() {
        val status = status(ready.copy(docked = true, enabled = true))
        assertEquals(R.string.dock_overall_playing, status.headline)
        assertEquals(StatusTone.Good, status.tone)
        assertEquals(R.string.dock_on, status.forwarding.label)
        assertEquals("8BitDo Pro 2", status.controller.detailText)
    }

    @Test
    fun retroidControlsChoiceShowsForwardingOff() {
        val undocked = status(ready.copy(dockController = DockController.BuiltIn))
        assertEquals(R.string.dock_summary_ready_retroid, undocked.summary)
        assertEquals(R.string.dock_off, undocked.forwarding.label)
        val docked = status(ready.copy(docked = true, dockController = DockController.BuiltIn))
        assertEquals(R.string.dock_overall_retroid_controls, docked.headline)
    }

    @Test
    fun theSwitchForThisDockDecidesForwarding() {
        val switched = ready.copy(docked = true, inDockSession = true, sessionChoice = DockController.BuiltIn)
        assertEquals(R.string.dock_off, status(switched).forwarding.label)
    }

    @Test
    fun missingControllersAreNamed() {
        val noPad = status(ready.copy(externalDevice = null))
        assertEquals(R.string.dock_overall_no_controller, noPad.headline)
        assertEquals(R.string.dock_no_external_controller_detected, noPad.controller.label)
        val noBuiltIn = status(ready.copy(localDevice = null))
        assertEquals(R.string.dock_overall_retroid_not_found, noBuiltIn.headline)
        assertEquals(StatusTone.Bad, noBuiltIn.tone)
    }

    @Test
    fun playersTwoToFourWithoutControllerOneSaySo() {
        val status =
            status(
                ready.copy(
                    docked = true,
                    enabled = true,
                    externalDevice = null,
                    playersTwoToFourOnly = true,
                    dockPads = listOf(DockPlayer(2, "8BitDo Pro 2")),
                ),
            )
        assertEquals(R.string.dock_overall_players_two_to_four, status.headline)
        assertEquals(R.string.dock_controller_connected, status.controller.label)
    }

    @Test
    fun offAndBrokenStatesComeFirst() {
        val off = status(ready.copy(docked = true, enabled = true), master = false)
        assertEquals(R.string.dock_overall_off, off.headline)
        assertEquals(R.string.dock_off, off.forwarding.label)
        assertEquals(
            R.string.mirror_this_build_s_forwarding_daemon,
            status(ready.copy(docked = true, daemonIncompatible = true)).summary,
        )
        assertEquals(R.string.dock_overall_checking, status(MirrorUiState()).headline)
    }

    @Test
    fun aTabStillLoadingDoesNotReportTheBuiltInControllerMissing() {
        val status = status(MirrorUiState())
        assertEquals(R.string.dock_scanning, status.forwarding.label)
        assertEquals(R.string.dock_scanning, status.controller.label)
    }

    @Test
    fun aRestartInProgressIsStartingAndConnecting() {
        val status = status(ready.copy(docked = true, restartWaiting = true))
        assertEquals(R.string.dock_overall_starting, status.headline)
        assertEquals(R.string.dock_starting, status.forwarding.label)
        assertEquals(R.string.dock_connecting, status.controller.label)
    }

    @Test
    fun aSwitchForThisDockIsNotBlamedOnTheSetting() {
        val switched = ready.copy(docked = true, inDockSession = true, sessionChoice = DockController.BuiltIn)
        assertEquals(R.string.dock_summary_retroid_controls_this_dock, status(switched).summary)
        val setting = ready.copy(docked = true, dockController = DockController.BuiltIn)
        assertEquals(R.string.dock_summary_retroid_controls, status(setting).summary)
    }

    @Test
    fun aFailedStartIsShownAsAProblemAndNotAsStarting() {
        val failed = status(ready.copy(docked = true, startFailed = true))
        assertEquals(R.string.dock_overall_problem, failed.headline)
        assertEquals(R.string.dock_summary_start_failed, failed.summary)
        assertEquals(R.string.dock_detail_start_failed, failed.forwarding.detail)
        // Stale once undocked or forwarding.
        assertEquals(R.string.dock_overall_ready, status(ready.copy(startFailed = true)).headline)
        val running = ready.copy(docked = true, enabled = true, startFailed = true)
        assertEquals(R.string.dock_overall_playing, status(running).headline)
    }

    @Test
    fun aFailedStartWithOnlyPlayersTwoToFourIsAProblemToo() {
        val failed = status(ready.copy(docked = true, externalDevice = null, startFailed = true))
        assertEquals(R.string.dock_overall_problem, failed.headline)
    }

    @Test
    fun standbyWhileDockedDoesNotWaitForADock() {
        val docked = status(ready.copy(docked = true, externalDevice = null))
        assertEquals(R.string.dock_detail_starts_when_ready, docked.forwarding.detail)
        assertEquals(R.string.dock_detail_starts_when_docked, status(ready).forwarding.detail)
    }

    @Test
    fun aLoadingTabDoesNotClaimToBeUndocked() {
        assertEquals(R.string.dock_scanning, status(MirrorUiState()).display.label)
    }

    private val second = ControllerDevice("8BitDo Pro 2", "/dev/input/event10", "pad", 3, stableId = "uniq/two")

    @Test
    fun onlyControllerTwoConnectedIsGreenAndListedAsPlayerTwo() {
        val slots = listOf("uniq/one", "uniq/two", "", "")
        val players = dockPlayers(slots, listOf(builtIn, second), playerOne = null)
        assertEquals(listOf(DockPlayer(2, "8BitDo Pro 2")), players)

        val alone = ready.copy(externalDevice = null, dockPads = players)
        for (mirror in listOf(alone, alone.copy(docked = true, enabled = true, playersTwoToFourOnly = true))) {
            val row = status(mirror).controller

            assertEquals(R.string.dock_controller_connected, row.label)
            assertEquals(StatusTone.Good, row.tone)
            assertEquals(players, row.players)
        }
        assertEquals(R.string.dock_overall_ready, status(alone).headline)
    }

    @Test
    fun ownNamesAreShownForPlayersAndForThePadThatIsNotPlaying() {
        val first = pad.copy(stableId = "uniq/one")
        val names = mapOf("uniq/one" to "Blue", "uniq/two" to "Red")
        val players =
            dockPlayers(listOf("uniq/one", "uniq/two", "", ""), listOf(builtIn, first, second), first, ownNames = names)
        assertEquals(listOf(DockPlayer(1, "Blue"), DockPlayer(2, "Red")), players)

        val idle =
            ready.copy(externalDevice = first, dockPads = players.take(1), dockController = DockController.BuiltIn)
        assertEquals("Blue", status(idle).controller.detailText)
    }

    @Test
    fun everyConnectedControllerIsListedInPlayerOrder() {
        val first = pad.copy(stableId = "uniq/one")

        val players = dockPlayers(listOf("uniq/one", "uniq/two", "", ""), listOf(second, builtIn, first), first)

        assertEquals(listOf(1, 2), players.map { it.player })
        // Same model: each line has to say which pad it is.
        assertEquals(2, players.map { it.name }.toSet().size)
    }

    @Test
    fun anEmptyControllerOneListsThePadPickedForIt() {
        val first = pad.copy(stableId = "uniq/one")

        val players = dockPlayers(listOf("", "uniq/two", "", ""), listOf(first, second), first)

        assertEquals(listOf(1, 2), players.map { it.player })
    }

    @Test
    fun theControllerOnePadIsNotAPlayerWhileTheRetroidsControlsPlay() {
        val players = listOf(DockPlayer(1, "A"), DockPlayer(2, "B"))

        val row = status(ready.copy(dockController = DockController.BuiltIn, dockPads = players)).controller

        assertEquals(listOf(DockPlayer(2, "B")), row.players)
    }

    @Test
    fun withEverySlotEmptyTheOtherPadsAreListedAsPlayersTwoToFour() {
        val first = pad.copy(stableId = "uniq/one")

        val players = dockPlayers(listOf("", "", "", ""), listOf(builtIn, first, second), first)

        assertEquals(listOf(1, 2), players.map { it.player })
    }

    @Test
    fun aPickedPadThatAlsoHasASlotIsListedOnce() {
        val players = dockPlayers(listOf("", "uniq/two", "", ""), listOf(second), second)

        assertEquals(listOf(2), players.map { it.player })
    }

    @Test
    fun aFilledControllerOneIsNotReplacedByAnotherPick() {
        val players = dockPlayers(listOf("uniq/gone", "uniq/two", "", ""), listOf(pad, second), pad)

        assertEquals(listOf(2), players.map { it.player })
    }

    @Test
    fun playersTwoToFourWithNobodyListedAreNotCalledConnected() {
        val mirror = ready.copy(docked = true, enabled = true, externalDevice = null, playersTwoToFourOnly = true)

        assertEquals(R.string.dock_no_external_controller_detected, status(mirror).controller.label)
    }

    @Test
    fun aFailedLaunchDoesNotHideAnotherProblemOnceForwardingRuns() {
        val problem = R.string.notification_forwarding_error_open_the_app
        val failed = ready.copy(docked = true, startFailed = true, problem = problem)
        assertEquals(R.string.dock_summary_start_failed, status(failed).summary)
        assertEquals(problem, status(failed.copy(enabled = true)).summary)
    }

    @Test
    fun aFailedLaunchIsNotAProblemWhileTheRetroidsControlsPlay() {
        val builtInPlays = ready.copy(docked = true, startFailed = true, dockController = DockController.BuiltIn)
        assertEquals(R.string.dock_overall_retroid_controls, status(builtInPlays).headline)
    }

    @Test
    fun anIncompatibleDaemonKeepsItsOwnWordsUnlessTheAppIsOff() {
        val problem = R.string.notification_forwarding_error_open_the_app
        val incompatible = ready.copy(docked = true, daemonIncompatible = true, problem = problem)

        val on = status(incompatible)
        assertEquals(R.string.mirror_this_build_s_forwarding_daemon, on.summary)
        assertEquals(R.string.dock_off, on.forwarding.label)
        assertEquals(R.string.dock_detail_cant_start, on.forwarding.detail)
        assertEquals(problem, status(incompatible, master = false).summary)
    }

    @Test
    fun theForwardingRowSaysWhatIsForwardedOrWhyNothingIs() {
        val docked = ready.copy(docked = true)
        val builtInPlays = docked.copy(dockController = DockController.BuiltIn)

        fun detail(
            mirror: MirrorUiState,
            master: Boolean = true,
        ) = status(mirror, master).forwarding.detail
        assertEquals(R.string.dock_detail_app_off, detail(docked, master = false))
        assertEquals(R.string.dock_detail_in_use, detail(docked.copy(enabled = true)))
        assertEquals(R.string.dock_detail_retroid_controls, detail(builtInPlays))
        assertEquals(R.string.dock_detail_in_use, detail(builtInPlays.copy(enabled = true)))
        assertEquals(
            R.string.dock_detail_players_two_to_four,
            detail(builtInPlays.copy(enabled = true, playersTwoToFourOnly = true)),
        )
    }

    @Test
    fun aRestartIsStartingEvenWhileThePadIsGone() {
        val status = status(ready.copy(docked = true, externalDevice = null, restartWaiting = true))
        assertEquals(R.string.dock_overall_starting, status.headline)
    }

    @Test
    fun aPadWithNoNodeIsNotAController() {
        assertEquals(
            R.string.dock_overall_no_controller,
            status(ready.copy(externalDevice = pad.copy(path = ""))).headline,
        )
    }

    @Test
    fun theControllerOnePadIsAPlayerWhilePadsPlay() {
        val players = listOf(DockPlayer(1, "A"), DockPlayer(2, "B"))
        assertEquals(players, status(ready.copy(dockPads = players)).controller.players)
    }

    @Test
    fun aSwitchFromAnEarlierDockIsIgnored() {
        val stale = ready.copy(docked = true, inDockSession = false, sessionChoice = DockController.BuiltIn)
        assertEquals(R.string.dock_standby, status(stale).forwarding.label)
    }
}
