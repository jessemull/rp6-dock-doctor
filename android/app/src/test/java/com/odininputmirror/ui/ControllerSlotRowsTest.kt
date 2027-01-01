package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerSlotRowsTest {
    @Test
    fun connectedPadBackfillsTheCachedSlotName() {
        val pad =
            ControllerDevice(
                name = "Live Pad",
                path = "/dev/input/event9",
                guid = "pad",
                controllerNumber = 2,
                stableId = "uniq/aa",
            )
        val labeled =
            controllerSlotRows(
                slots = listOf("uniq/aa", "", "", ""),
                names = listOf("Old Name", "", "", ""),
                devices = listOf(pad),
                favoriteExternalName = null,
            )
        assertEquals("Live Pad", labeled.rows[0].displayName)
        assertTrue(labeled.rows[0].connected)
        assertEquals(listOf("Live Pad", "", "", ""), labeled.namesToBackfill)
    }

    @Test
    fun assignedMissingPadKeepsCachedNameAndShowsAway() {
        val labeled =
            controllerSlotRows(
                slots = listOf("uniq/aa", "", "", ""),
                names = listOf("Couch Pad", "", "", ""),
                devices = emptyList(),
                favoriteExternalName = "Favorite",
            )
        assertEquals("Couch Pad", labeled.rows[0].displayName)
        assertEquals(false, labeled.rows[0].connected)
        assertNull(labeled.namesToBackfill)
    }

    @Test
    fun aPadReportedUnpairedIsForgottenEvenWhenThePairingListReadsEmpty() {
        val slots = listOf("uniq/aa:bb:cc:a1:b2:c3", "uniq/aa:bb:cc:d4:e5:f6", "", "")
        assertEquals(setOf(0), forgottenSlots(slots, emptyList(), null, emptySet(), setOf("AA:BB:CC:A1:B2:C3")))
    }

    private fun pad(
        id: String,
        number: Int,
        name: String = "8BitDo N30 Pro 2",
        path: String = "/dev/input/event$number",
    ) = ControllerDevice(name = name, path = path, guid = "g", controllerNumber = number, stableId = id)

    @Test
    fun sameNamePadsGetTheEndOfTheirAddressAndKeepPlainSavedNames() {
        val first = pad("uniq/aa:bb:cc:a1:b2:c3", 2)
        val second = pad("uniq/aa:bb:cc:d4:e5:f6", 3)
        val labeled =
            controllerSlotRows(
                slots = listOf(first.stableId!!, second.stableId!!, "", ""),
                names = listOf("", "", "", ""),
                devices = listOf(first, second),
                favoriteExternalName = null,
            )

        assertEquals("8BitDo N30 Pro 2 (B2:C3)", labeled.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2 (E5:F6)", labeled.rows[1].displayName)
        assertEquals("8BitDo N30 Pro 2 (E5:F6)", labeled.padLabels[second.stableId])
        assertEquals(listOf("8BitDo N30 Pro 2", "8BitDo N30 Pro 2", "", ""), labeled.namesToBackfill)
    }

    private val macA = "uniq/aa:bb:cc:a1:b2:c3"
    private val macB = "uniq/aa:bb:cc:d4:e5:f6"
    private val bothPaired = setOf("AA:BB:CC:A1:B2:C3", "AA:BB:CC:D4:E5:F6")
    private val savedNames = listOf("8BitDo N30 Pro 2", "8BitDo N30 Pro 2", "", "")

    @Test
    fun aPadThatIsOffButStillPairedKeepsBothTags() {
        val labeled =
            controllerSlotRows(
                slots = listOf(macA, macB, "", ""),
                names = savedNames,
                devices = listOf(pad(macA, 2)),
                favoriteExternalName = null,
                bondedMacs = bothPaired,
            )

        assertEquals("8BitDo N30 Pro 2 (B2:C3)", labeled.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2 (E5:F6)", labeled.rows[1].displayName)
        assertEquals(false, labeled.rows[1].connected)
    }

    @Test
    fun aForgottenPadNoLongerTagsThePadThatStays() {
        val labeled =
            controllerSlotRows(
                slots = listOf(macA, macB, "", ""),
                names = savedNames,
                devices = listOf(pad(macA, 2)),
                favoriteExternalName = null,
                bondedMacs = setOf("AA:BB:CC:A1:B2:C3"),
            )

        assertEquals("8BitDo N30 Pro 2", labeled.rows[0].displayName)
        assertTrue(labeled.padLabels.isEmpty())
    }

    @Test
    fun aForgottenPadsSlotIsClearedButNeverAConnectedOne() {
        val devices = listOf(pad(macA, 2))
        val bothOnce = setOf("AA:BB:CC:A1:B2:C3", "AA:BB:CC:D4:E5:F6")

        fun forgotten(
            slots: List<String>,
            bonded: Set<String>?,
            everBonded: Set<String> = bothOnce,
        ) = forgottenSlots(slots, devices, bonded, everBonded)

        assertEquals(setOf(1), forgotten(listOf(macA, macB, "", ""), setOf("AA:BB:CC:A1:B2:C3")))
        // Connected but missing from the list (a stale read): left alone.
        assertEquals(emptySet<Int>(), forgotten(listOf(macA, "", "", ""), setOf("AA:BB:CC:D4:E5:F6")))
        // The paired list could not be read: nothing is cleared.
        assertEquals(emptySet<Int>(), forgotten(listOf(macA, macB, "", ""), null))
        // A USB serial that happens to be twelve hex digits has no pairing to check.
        assertEquals(
            emptySet<Int>(),
            forgottenSlots(listOf("uniq/aabbccdd0112", "", "", ""), emptyList(), bothOnce, bothOnce),
        )
        // A USB pad that reports a Bluetooth address it was never paired with keeps its slot.
        assertEquals(
            emptySet<Int>(),
            forgotten(listOf(macA, macB, "", ""), setOf("AA:BB:CC:A1:B2:C3"), setOf("AA:BB:CC:A1:B2:C3")),
        )
    }

    @Test
    fun sameNamePadsWithoutAnAddressAreNumberedOnlyWhileBothAreConnected() {
        val first = pad("2dc8:2865/name/8bitdo n30 pro 2", 2)
        val second = pad("2dc8:2865/name/8bitdo n30 pro 2/2", 3)
        val slots = listOf(first.stableId!!, second.stableId!!, "", "")

        val both = controllerSlotRows(slots, savedNames, listOf(first, second), null, bondedMacs = bothPaired)
        assertEquals("8BitDo N30 Pro 2 (#1)", both.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2 (#2)", both.rows[1].displayName)

        val unplugged = controllerSlotRows(slots, savedNames, listOf(first), null, bondedMacs = bothPaired)
        assertEquals("8BitDo N30 Pro 2", unplugged.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2", unplugged.rows[1].displayName)
    }

    @Test
    fun fourIdenticalPadsGetFourDifferentTags() {
        val ids = listOf(macA, macB, "uniq/aa:bb:cc:11:22:33", "uniq/aa:bb:cc:44:55:66")
        val devices = ids.mapIndexed { index, id -> pad(id, index + 2) }
        val labeled = controllerSlotRows(ids, listOf("", "", "", ""), devices, null)

        assertEquals(
            listOf(
                "8BitDo N30 Pro 2 (B2:C3)",
                "8BitDo N30 Pro 2 (E5:F6)",
                "8BitDo N30 Pro 2 (22:33)",
                "8BitDo N30 Pro 2 (55:66)",
            ),
            labeled.rows.map { it.displayName },
        )
    }

    @Test
    fun padsWhoseAddressesEndAlikeShowMoreOfTheAddress() {
        val ids = listOf("uniq/aa:bb:cc:a1:b2:c3", "uniq/aa:bb:cc:dd:b2:c3")
        val devices = ids.mapIndexed { index, id -> pad(id, index + 2) }
        val labeled = controllerSlotRows(ids + listOf("", ""), listOf("", "", "", ""), devices, null)

        assertEquals(
            listOf("8BitDo N30 Pro 2 (A1:B2:C3)", "8BitDo N30 Pro 2 (DD:B2:C3)"),
            labeled.rows.take(2).map { it.displayName },
        )
    }

    private val xbox = "AA:BB:CC:33:00:63"

    @Test
    fun aPairedPadThatIsOffAndInNoSlotStaysPickableAsAway() {
        val labeled =
            controllerSlotRows(
                slots = listOf("", "", "", ""),
                names = listOf("", "", "", ""),
                devices = emptyList(),
                favoriteExternalName = null,
                bondedMacs = setOf(xbox),
                seenPads = mapOf(xbox to "Xbox Wireless Controller"),
            )
        assertEquals(listOf(AwayPad("uniq/aa:bb:cc:33:00:63", "Xbox Wireless Controller")), labeled.awayPads)
    }

    @Test
    fun aConnectedPadOrOneAlreadyInASlotIsNotListedAsAway() {
        val connected = pad("uniq/aa:bb:cc:33:00:63", 2, name = "Xbox Wireless Controller")
        val whileOn =
            controllerSlotRows(
                slots = listOf("", "", "", ""),
                names = listOf("", "", "", ""),
                devices = listOf(connected),
                favoriteExternalName = null,
                bondedMacs = setOf(xbox),
                seenPads = mapOf(xbox to "Xbox Wireless Controller"),
            )
        assertTrue(whileOn.awayPads.isEmpty())
        val inASlot =
            controllerSlotRows(
                slots = listOf("", "uniq/aa:bb:cc:33:00:63", "", ""),
                names = listOf("", "Xbox Wireless Controller", "", ""),
                devices = emptyList(),
                favoriteExternalName = null,
                bondedMacs = setOf(xbox),
                seenPads = mapOf(xbox to "Xbox Wireless Controller"),
            )
        assertTrue(inASlot.awayPads.isEmpty())
    }

    @Test
    fun aPadThatIsNoLongerPairedIsNotListedAndNothingIsClaimedWhenPairingCannotBeRead() {
        val seen = mapOf(xbox to "Xbox Wireless Controller")
        val forgotten =
            controllerSlotRows(
                listOf("", "", "", ""),
                listOf("", "", "", ""),
                emptyList(),
                null,
                setOf("AA:BB:CC:DD:EE:FF"),
                seen,
            )
        assertTrue(forgotten.awayPads.isEmpty())
        val unreadable =
            controllerSlotRows(listOf("", "", "", ""), listOf("", "", "", ""), emptyList(), null, null, seen)
        assertTrue(unreadable.awayPads.isEmpty())
    }

    @Test
    fun twoAwayPadsOfOneNameAreToldApart() {
        val labeled =
            controllerSlotRows(
                slots = listOf("", "", "", ""),
                names = listOf("", "", "", ""),
                devices = emptyList(),
                favoriteExternalName = null,
                bondedMacs = bothPaired,
                seenPads = mapOf("AA:BB:CC:A1:B2:C3" to "8BitDo N30 Pro 2", "AA:BB:CC:D4:E5:F6" to "8BitDo N30 Pro 2"),
            )
        assertEquals(
            setOf("8BitDo N30 Pro 2 (B2:C3)", "8BitDo N30 Pro 2 (E5:F6)"),
            labeled.awayPads.map { labeled.padLabels.getValue(it.stableId) }.toSet(),
        )
    }

    @Test
    fun aUniqueNameGetsNoTag() {
        val only = pad("uniq/aa:bb:cc:a1:b2:c3", 2)
        val labeled =
            controllerSlotRows(listOf(only.stableId!!, "", "", ""), listOf("", "", "", ""), listOf(only), null)
        assertEquals("8BitDo N30 Pro 2", labeled.rows[0].displayName)
        assertTrue(labeled.padLabels.isEmpty())
    }

    @Test
    fun anAwayPadWithNoSavedNameFallsBackToTheFavoriteThenItsId() {
        val rows =
            controllerSlotRows(listOf(macA, macB, "", ""), listOf("", "", "", ""), emptyList(), "Couch Pad").rows
        assertEquals(listOf("Couch Pad", macB, "", ""), rows.map { it.displayName })
        for (favorite in listOf(null, " ")) {
            val named = controllerSlotRows(listOf(macA, "", "", ""), listOf("", "", "", ""), emptyList(), favorite)
            assertEquals(macA, named.rows[0].displayName)
        }
    }

    @Test
    fun aConnectedPadWithNoNameIsNotSavedOverTheStoredOne() {
        val labeled =
            controllerSlotRows(listOf(macA, "", "", ""), savedNames, listOf(pad(macA, 2, name = "")), null)
        assertNull(labeled.namesToBackfill)
        assertTrue(labeled.rows[0].connected)
    }

    @Test
    fun onlyTheEndsOfTheListCannotMoveFurther() {
        val rows = controllerSlotRows(listOf("", "", "", ""), listOf("", "", "", ""), emptyList(), null).rows
        assertEquals(listOf(false, true, true, true), rows.map { it.canMoveUp })
        assertEquals(listOf(true, true, true, false), rows.map { it.canMoveDown })
        assertTrue(rows.all { it.connected && it.displayName.isEmpty() })
    }

    @Test
    fun anOwnNameIsShownAndTheReportedOneIsStillSaved() {
        val labeled =
            controllerSlotRows(
                slots = listOf("2022:3001/$macA", macB, "", ""),
                names = listOf("", "8BitDo N30 Pro 2", "", ""),
                devices = listOf(pad(macA, 2)),
                favoriteExternalName = null,
                ownNames = mapOf(macA to "Couch", macB to "Spare"),
            )

        assertEquals(listOf("Couch", "Spare", "", ""), labeled.rows.map { it.displayName })
        assertEquals("8BitDo N30 Pro 2", labeled.namesToBackfill?.first())
        assertEquals(RenameTarget("2022:3001/$macA", "Couch", "8BitDo N30 Pro 2"), labeled.rows[0].rename)
        assertNull(labeled.rows[2].rename)
    }

    @Test
    fun twoPadsGivenOneNameAreStillToldApart() {
        val labeled =
            controllerSlotRows(
                slots = listOf(macA, xboxId, "", ""),
                names = listOf("", "", "", ""),
                devices = listOf(pad(macA, 2), pad(xboxId, 3, name = "Xbox Wireless Controller")),
                favoriteExternalName = null,
                ownNames = mapOf(macA to "Couch", xboxId to "couch"),
            )

        assertEquals(listOf("Couch (B2:C3)", "couch (00:63)"), labeled.rows.take(2).map { it.displayName })
        // The box edits the name itself, without the tag.
        assertEquals("Couch", labeled.rows[0].rename?.name)
    }

    @Test
    fun aPadThatIsOffAndCannotBePairedKeepsItsOwnName() {
        val usb = "2dc8:2865/name/8bitdo n30 pro 2"
        val rows =
            controllerSlotRows(
                listOf(usb, "", "", ""),
                savedNames,
                emptyList(),
                null,
                ownNames = mapOf(usb to "Desk"),
            ).rows
        assertEquals("Desk", rows[0].displayName)
    }

    private val xboxId = "uniq/aa:bb:cc:33:00:63"

    private val internal =
        ControllerDevice(
            name = "Retroid Pocket Controller",
            path = "/dev/input/event7",
            guid = "rp",
            controllerNumber = 1,
            isInternal = true,
        )
    private val slotOne = pad("uniq/aa:bb:cc:a1:b2:c3", 2, path = "/dev/input/event9")
    private val unassigned = pad("uniq/aa:bb:cc:d4:e5:f6", 3)
    private val slots = listOf(slotOne.stableId!!, "uniq/aa:bb:cc:dd:ee:02", "", "")
    private val devices = listOf(internal, slotOne, unassigned)

    @Test
    fun aPadThatIsNotForwardedPressesAsItself() {
        val id = identifyPressedPad(PressedPad("8BitDo N30 Pro 2", 3), devices, slots, forwardedSource = null)
        assertEquals(unassigned.stableId, id)
    }

    @Test
    fun aBuiltInPressNamesTheForwardedPadOnlyWhileForwarding() {
        val pressed = PressedPad("Retroid Pocket Controller", 1)
        assertEquals(
            slotOne.stableId,
            identifyPressedPad(pressed, devices, slots, forwardedSource = "/dev/input/event9"),
        )
        assertNull(identifyPressedPad(pressed, devices, slots, forwardedSource = null))
    }

    @Test
    fun aDockPadPressNamesItsSlot() {
        assertEquals("uniq/aa:bb:cc:dd:ee:02", identifyPressedPad(PressedPad("Dock Pad 2", 8), devices, slots, null))
        assertNull(identifyPressedPad(PressedPad("Dock Pad 3", 9), devices, slots, null))
    }

    @Test
    fun anUnknownDeviceNamesNothing() {
        assertNull(identifyPressedPad(PressedPad("Keyboard", 0), devices, slots, null))
        assertNull(identifyPressedPad(PressedPad("Other", 7), devices, slots, null))
    }
}
