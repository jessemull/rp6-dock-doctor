package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupPadsTest {
    @Test
    fun assignedConnectedPadsAreListedInSlotOrder() {
        val pads =
            setupPadChoices(
                slotIds = listOf("a", "b", "", ""),
                devices = listOf(device("b", "Xbox"), device("a", "8BitDo")),
                playerOne = device("a", "8BitDo"),
            )
        assertEquals(listOf(SetupPadChoice(1, "8BitDo"), SetupPadChoice(2, "Xbox")), pads.withoutRename())
    }

    @Test
    fun automaticPlayerOneIsIncludedWhenSlotOneIsEmpty() {
        val pads =
            setupPadChoices(
                slotIds = listOf("", "b", "", ""),
                devices = listOf(device("auto", "8BitDo"), device("b", "Xbox")),
                playerOne = device("auto", "8BitDo"),
            )
        assertEquals(listOf(SetupPadChoice(1, "8BitDo"), SetupPadChoice(2, "Xbox")), pads.withoutRename())
    }

    @Test
    fun disconnectedAssignmentsAreOmitted() {
        val pads =
            setupPadChoices(
                slotIds = listOf("a", "gone", "", ""),
                devices = listOf(device("a", "8BitDo")),
                playerOne = device("a", "8BitDo"),
            )
        assertEquals(listOf(SetupPadChoice(1, "8BitDo")), pads.withoutRename())
    }

    @Test
    fun anOwnNameIsShownAndOffersTheReportedOneBack() {
        val pads =
            setupPadChoices(
                slotIds = listOf("a", "b", "", ""),
                devices = listOf(device("a", "8BitDo"), device("b", "Xbox")),
                playerOne = null,
                ownNames = mapOf("a" to "Couch"),
            )
        assertEquals(listOf("Couch", "Xbox"), pads.map { it.name })
        assertEquals(RenameTarget("a", "Couch", "8BitDo"), pads[0].rename)
    }

    private fun List<SetupPadChoice>.withoutRename() = map { it.copy(rename = null) }

    @Test
    fun sameNamePadsGetTheControllersStyleTag() {
        val pads =
            setupPadChoices(
                slotIds = listOf("uniq/aa:bb:cc:a1:b2:c3", "uniq/aa:bb:cc:d4:e5:f6", "", ""),
                devices =
                    listOf(
                        device("uniq/aa:bb:cc:a1:b2:c3", "8BitDo N30 Pro 2"),
                        device("uniq/aa:bb:cc:d4:e5:f6", "8BitDo N30 Pro 2"),
                    ),
                playerOne = device("uniq/aa:bb:cc:a1:b2:c3", "8BitDo N30 Pro 2"),
            )
        assertEquals(
            listOf(
                SetupPadChoice(1, "8BitDo N30 Pro 2 (B2:C3)"),
                SetupPadChoice(2, "8BitDo N30 Pro 2 (E5:F6)"),
            ),
            pads.withoutRename(),
        )
    }

    @Test
    fun forwardedSetupFollowsTheStableIdWhenTheEventPathIsReused() {
        val original =
            ControllerDevice(
                name = "Original",
                path = "/dev/input/event12",
                guid = "045e:028e",
                controllerNumber = 2,
                stableId = "uniq/original",
            )
        val replacement =
            ControllerDevice(
                name = "Replacement",
                path = "/dev/input/event10",
                guid = "045e:028e",
                controllerNumber = 3,
                stableId = "uniq/replacement",
            )
        val extra =
            ExtraPadSlot(
                slot = 2,
                source = "/dev/input/event10",
                sourceStableId = "uniq/original",
            )
        assertEquals(original, forwardedSetupDevice(listOf(replacement, original), extra))
        assertNull(
            forwardedSetupDevice(
                listOf(replacement),
                extra.copy(sourceStableId = null),
            ),
        )
    }

    @Test
    fun disconnectedPlayerOnePlaceholderIsOmitted() {
        val pads =
            setupPadChoices(
                slotIds = listOf("gone", "", "", ""),
                devices = emptyList(),
                playerOne =
                    ControllerDevice(
                        name = "Away Pad",
                        path = "",
                        guid = "",
                        controllerNumber = 0,
                        stableId = "gone",
                    ),
            )
        assertEquals(emptyList<SetupPadChoice>(), pads)
    }

    private fun device(
        id: String,
        name: String,
    ) = ControllerDevice(
        name = name,
        path = "/dev/input/$id",
        guid = id,
        controllerNumber = 1,
        stableId = id,
    )
}
