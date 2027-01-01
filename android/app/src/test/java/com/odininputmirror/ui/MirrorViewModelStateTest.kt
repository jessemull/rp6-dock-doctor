package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MirrorViewModelStateTest {
    @Test
    fun savedExternalIsNotTakenFromARecycledEventPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val recycled = device("Other pad", "/dev/input/event9", "other", number = 1)
        val (_, external) =
            displayed(
                status(source = "/dev/input/event9", sourceGuid = "saved-guid"),
                listOf(local, recycled),
            )
        assertEquals("Waiting for external controller", external?.name)
        assertEquals("", external?.path)
    }

    @Test
    fun theBuiltInPadOnARecycledEventPathDoesNotHideTheSavedExternal() {
        val local = device("Built-in", "/dev/input/event9", "builtin", internal = true, number = 1)
        val (_, external) =
            displayed(status(source = "/dev/input/event9", sourceGuid = "saved-guid"), listOf(local))
        assertEquals("Waiting for external controller", external?.name)
    }

    @Test
    fun savedExternalMatchesGuidWhenTheEventPathMoved() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val saved = device("Saved pad", "/dev/input/event11", "saved-guid", number = 1)
        val (_, external) =
            displayed(
                status(source = "/dev/input/event9", sourceGuid = "saved-guid"),
                listOf(local, saved),
            )
        assertEquals("Saved pad", external?.name)
        assertEquals("/dev/input/event11", external?.path)
    }

    @Test
    fun savedExternalPrefersStableIdOverGuidAndPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val saved =
            device(
                name = "Saved pad",
                path = "/dev/input/event11",
                guid = "other-guid",
                number = 1,
                stableId = "uniq/aa",
            )
        val (_, external) =
            displayed(
                status(source = "/dev/input/event9", sourceGuid = "saved-guid", manualExternalId = "uniq/aa"),
                listOf(local, saved),
            )
        assertEquals("Saved pad", external?.name)
    }

    @Test
    fun absentManualPickDoesNotFallBackToWhateverOwnsTheOldPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val recycled = device("Other pad", "/dev/input/event9", "other", number = 2)
        val (_, external) =
            displayed(
                status(source = "/dev/input/event9", sourceGuid = "saved-guid", manualExternalGuid = "saved-guid"),
                listOf(local, recycled),
            )
        assertNull(external)
    }

    @Test
    fun assignedPlayerOneAwayStillNamesTheSavedPad() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val away =
            status().copy(
                controllerSlotIds = listOf("uniq/p1", "", "", ""),
                favoriteExternalId = "uniq/p1",
                favoriteExternalName = "Couch Pad",
            )
        val (_, external) = displayed(away, listOf(local))
        assertEquals("Couch Pad", external?.name)
        assertEquals("", external?.path)
        assertEquals("Blue", displayed(away, listOf(local), mapOf("uniq/p1" to "Blue")).second?.name)
    }

    @Test
    fun noBuiltInPadIsShownWhenNoneIsListedEvenWithASavedTarget() {
        val pad = device("Couch Pad", "/dev/input/event5", "builtin", number = 1, stableId = "uniq/p1")
        val (local, external) =
            displayed(
                status().copy(target = "/dev/input/event5", targetGuid = "builtin"),
                listOf(pad),
            )
        assertNull(local)
        assertNull(external)
    }

    @Test
    fun theControllerPlayingAsPlayerOneIsNamedHoweverTheyAreListed() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val playing = device("Playing", "/dev/input/event9", "a", number = 2, stableId = "uniq/a")
        val other = device("Other", "/dev/input/event11", "b", number = 0, stableId = "uniq/b")
        // A hidden controller is listed first, whoever plays.
        val listed = listOf(other, local, playing)
        val held = ExtraPadSlot(1, playing.path, sourceStableId = playing.stableId)

        assertEquals("Playing", displayed(status().copy(heldPlayerOne = held), listed).second?.name)
        assertEquals("Other", displayed(status(), listed).second?.name)
        // A choice of Controller 1 comes first.
        val chosen = status().copy(heldPlayerOne = held, controllerSlotIds = listOf("uniq/b", "", "", ""))
        assertEquals("Other", displayed(chosen, listed).second?.name)
    }

    private fun device(
        name: String,
        path: String,
        guid: String,
        internal: Boolean = false,
        number: Int = 0,
        stableId: String? = null,
    ) = ControllerDevice(
        name = name,
        path = path,
        guid = guid,
        controllerNumber = number,
        isInternal = internal,
        stableId = stableId,
    )

    private fun status(
        source: String? = null,
        sourceGuid: String? = null,
        manualExternalGuid: String? = null,
        manualExternalId: String? = null,
    ) = MirrorStatus(
        running = false,
        expectedRunning = false,
        source = source,
        target = null,
        sourceGuid = sourceGuid,
        targetGuid = null,
        homeAsBack = false,
        selectR1Home = false,
        virtualMouse = false,
        selectL1Back = false,
        docked = true,
        manualInternalGuid = null,
        manualExternalGuid = manualExternalGuid,
        manualExternalId = manualExternalId,
    )

    private fun displayed(
        status: MirrorStatus,
        available: List<ControllerDevice>,
        ownNames: Map<String, String> = emptyMap(),
    ) = displayedControllers(
        status,
        available,
        ControllerPlaceholders(
            playerOne = "Controller 1",
            waitingExternal = "Waiting for external controller",
        ),
        ownNames,
    )
}
