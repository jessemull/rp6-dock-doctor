package com.odininputmirror.ui

import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import org.junit.Assert.assertEquals
import org.junit.Test

class DockStatusLineTest {
    private val builtIn =
        ControllerDevice("Retroid Pocket Controller", "/dev/input/event5", "builtin", 1, isInternal = true)
    private val pad = ControllerDevice("8BitDo Pro 2", "/dev/input/event9", "pad", 2)
    private val ready = MirrorUiState(loading = false, localDevice = builtIn, externalDevice = pad)

    private fun line(
        mirror: MirrorUiState,
        master: Boolean = true,
    ) = dockStatusLine(mirror, master)

    @Test
    fun forwardingNamesTheController() {
        assertEquals(
            DockStatusLine(R.string.dock_status_playing_with, StatusTone.Good, "8BitDo Pro 2"),
            line(ready.copy(docked = true, enabled = true)),
        )
    }

    @Test
    fun playersTwoToFourWithoutControllerOneSaySo() {
        assertEquals(
            R.string.dock_status_players_two_to_four_only,
            line(ready.copy(docked = true, enabled = true, externalDevice = null, playersTwoToFourOnly = true)).text,
        )
    }

    @Test
    fun undockedSaysWhatDockingWillDo() {
        assertEquals(R.string.dock_status_ready, line(ready).text)
        assertEquals(R.string.dock_status_connect_then_dock, line(ready.copy(externalDevice = null)).text)
        assertEquals(
            R.string.dock_status_ready_built_in,
            line(ready.copy(dockController = DockController.BuiltIn)).text,
        )
    }

    @Test
    fun dockedWithoutAControllerIsWaiting() {
        assertEquals(
            R.string.dock_status_waiting_for_controller,
            line(ready.copy(docked = true, externalDevice = null)).text,
        )
    }

    @Test
    fun theSwitchForThisDockDecidesWhatIsPlaying() {
        val switched =
            ready.copy(docked = true, inDockSession = true, sessionChoice = DockController.BuiltIn)
        assertEquals(R.string.dock_status_playing_with_retroid, line(switched).text)
    }

    @Test
    fun offAndBrokenStatesComeFirst() {
        assertEquals(R.string.dock_status_off, line(ready.copy(docked = true, enabled = true), master = false).text)
        assertEquals(
            R.string.mirror_this_build_s_forwarding_daemon,
            line(ready.copy(docked = true, daemonIncompatible = true)).text,
        )
        assertEquals(R.string.dock_status_checking, line(MirrorUiState()).text)
    }
}
