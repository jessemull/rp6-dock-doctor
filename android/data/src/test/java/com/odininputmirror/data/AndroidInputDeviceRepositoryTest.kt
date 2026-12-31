package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MappingKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ODIN_VENDOR = 0x2020

class AndroidInputDeviceRepositoryTest {
    private val repository = AndroidInputDeviceRepository(pathExists = { true })

    // -- parseProcInputBlock -------------------------------------------------

    @Test
    fun parseProcInputBlockExtractsIdentityNameAndEventPath() {
        val block =
            """
            I: Bus=0003 Vendor=2020 Product=0112 Version=0000
            N: Name="Xbox Wireless Controller"
            P: Phys=
            S: Sysfs=/devices/virtual/input/input55
            U: Uniq=
            H: Handlers=event7 cpufreq
            """.trimIndent()

        val entry = repository.parseProcInputBlock(block)

        assertEquals("Xbox Wireless Controller", entry?.name)
        assertEquals("/dev/input/event7", entry?.path)
        assertEquals(0x0003, entry?.bus)
        assertEquals(0x2020, entry?.vendorId)
        assertEquals(0x0112, entry?.productId)
    }

    @Test
    fun parseProcInputBlockReadsVersion() {
        val block =
            """
            I: Bus=0005 Vendor=2dc8 Product=301c Version=0111
            N: Name="8BitDo Ultimate 2C Wireless"
            H: Handlers=event9
            """.trimIndent()

        assertEquals(0x0111, repository.parseProcInputBlock(block)?.version)
    }

    @Test
    fun parseProcInputBlockReturnsNullWhenIdentityLineMissing() {
        val block =
            """
            N: Name="Orphan device"
            H: Handlers=event3
            """.trimIndent()

        assertNull(repository.parseProcInputBlock(block))
    }

    @Test
    fun parseProcInputBlockReturnsNullWhenNoEventHandler() {
        val block =
            """
            I: Bus=0003 Vendor=2020 Product=0112 Version=0000
            N: Name="No event handler"
            H: Handlers=cpufreq kgsl
            """.trimIndent()

        assertNull(repository.parseProcInputBlock(block))
    }

    // -- computeMirroredNames -------------------------------------------------

    @Test
    fun computeMirroredNamesIncludesOnlyNonQuirkVendorEntries() {
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                ),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                ),
                procEntry(name = "Odin Controller", bus = BUS_USB, vendorId = ODIN_VENDOR, productId = 0x0111),
            )

        val mirroredNames = repository.computeMirroredNames(entries)

        assertEquals(setOf("8bitdo ultimate 2c wireless"), mirroredNames)
    }

    @Test
    fun computeMirroredNamesIsEmptyWhenNoMirroringQuirkDevicePresent() {
        // A generic handheld (no Odin-style mirroring quirk): nothing to disambiguate.
        val entries =
            listOf(
                procEntry(name = "Retro Pad", bus = BUS_USB, vendorId = 0x1234, productId = 0x5678),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                ),
            )

        assertTrue(repository.computeMirroredNames(entries).isEmpty())
    }

    // -- resolveControllerDevice: recognised Odin signature ------------------

    @Test
    fun internalControllerInXboxModeIsClassifiedAsInternal() {
        // The internal Odin controller reports a vendor/product that matches a known signature,
        // even though in Xbox mode its proc name is "Xbox Wireless Controller".
        val candidate =
            ControllerCandidate(
                name = "Xbox Wireless Controller",
                vendorId = ODIN_VENDOR,
                productId = 0x0112,
                controllerNumber = 1,
                guid = "guid-xbox-mode",
            )
        val entries =
            listOf(
                procEntry(name = "Xbox Wireless Controller", bus = BUS_USB, vendorId = ODIN_VENDOR, productId = 0x0112),
            )

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames = emptySet())

        assertTrue(result?.isInternal == true)
    }

    @Test
    fun internalControllerInOdinModeIsClassifiedAsInternal() {
        val candidate =
            ControllerCandidate(
                name = "Odin Controller",
                vendorId = ODIN_VENDOR,
                productId = 0x0111,
                controllerNumber = 1,
                guid = "guid-odin-mode",
            )
        val entries =
            listOf(
                procEntry(name = "Odin Controller", bus = BUS_USB, vendorId = ODIN_VENDOR, productId = 0x0111),
                // The mouse HID Odin also exposes shares the same vendor/product id but a different name.
                procEntry(
                    name = "ODIN Station Virtual Mouse",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                ),
            )

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames = emptySet())

        assertTrue(result?.isInternal == true)
        assertEquals("Odin Controller", result?.name)
    }

    @Test
    fun externalControllerMirroredUnderQuirkVendorIdIsNotClassifiedAsInternal() {
        // Odin re-exposes a connected external controller as a virtual node carrying its own
        // vendor/product id. The mirroredNames guard keeps it from being seen as the internal pad.
        val candidate =
            ControllerCandidate(
                name = "8BitDo Ultimate 2C Wireless",
                vendorId = ODIN_VENDOR,
                productId = 0x0111,
                controllerNumber = 3,
                guid = "guid-8bitdo",
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                ),
            )
        val mirroredNames = setOf("8bitdo ultimate 2c wireless")

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames)

        assertNotNull(result)
        assertFalse(result!!.isInternal)
    }

    @Test
    fun externalControllerWithDistinctVendorIsNotClassifiedAsInternal() {
        val candidate =
            ControllerCandidate(
                name = "8BitDo Ultimate 2C Wireless",
                vendorId = 0x2dc8,
                productId = 0x301b,
                controllerNumber = 3,
                guid = "guid-8bitdo-bt",
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                ),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                ),
            )
        val mirroredNames = repository.computeMirroredNames(entries)

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames)

        assertNotNull(result)
        assertFalse(result!!.isInternal)
        assertEquals(BUS_BLUETOOTH, entries.first { it.path == result?.path }.bus)
    }

    @Test
    fun externalControllerResolvesItsOdinQuirkTwinPath() {
        // Real BT node + the Odin re-exposed twin. The resolved device is the real node; its twin
        // (quirk vendor 0x2020, same name) is what the hide-external feature unlinks.
        val candidate =
            ControllerCandidate(
                name = "8BitDo Ultimate 2C Wireless",
                vendorId = 0x2dc8,
                productId = 0x301b,
                controllerNumber = 3,
                guid = "guid-8bitdo-bt",
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                    eventName = "event9",
                ),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )
        val mirroredNames = repository.computeMirroredNames(entries)

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames)

        assertEquals("/dev/input/event9", result?.path)
        assertEquals("/dev/input/event10", result?.hideNodePath)
    }

    @Test
    fun externalWithoutRealDevNodeHidesTheReExposedNodeItself() {
        // The firmware exposes only the Odin re-exposed node in /dev (the real BT node has no /dev
        // entry). The mirror source IS the quirk node, and that same node is the hide target.
        val repoNoRealDev = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event9" })
        val candidate =
            ControllerCandidate(
                name = "8BitDo Ultimate 2C Wireless",
                vendorId = ODIN_VENDOR,
                productId = 0x0111,
                controllerNumber = 3,
                guid = "guid-8bitdo",
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                    eventName = "event9",
                ),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )
        val mirroredNames = repoNoRealDev.computeMirroredNames(entries)

        val result = repoNoRealDev.resolveControllerDevice(candidate, entries, mirroredNames)

        assertEquals("/dev/input/event10", result?.path)
        assertEquals("/dev/input/event10", result?.hideNodePath)
        assertFalse(result?.isInternal == true)
    }

    @Test
    fun aTwinTheMirrorAlreadyHidStaysTheNodeToHide() {
        // Real pad in /dev, its twin unlinked by the running mirror. Answering the real node instead
        // would read as "hide something new" every tick and restart the mirror in a loop.
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { it != "/dev/input/event10" },
                hiddenNodesProvider = { setOf("/dev/input/event10") },
            )
        val candidate =
            ControllerCandidate(
                name = "8BitDo Ultimate 2C Wireless",
                vendorId = 0x2dc8,
                productId = 0x301b,
                controllerNumber = 3,
                guid = "guid-8bitdo",
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_BLUETOOTH,
                    vendorId = 0x2dc8,
                    productId = 0x301b,
                    eventName = "event9",
                ),
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )

        val result = repo.resolveControllerDevice(candidate, entries, repo.computeMirroredNames(entries))

        assertEquals("/dev/input/event9", result?.path)
        assertEquals("/dev/input/event10", result?.hideNodePath)
    }

    // -- hiddenSourceDevice (re-materialise a hidden mirror source from /proc) -----------

    @Test
    fun hiddenSourceIsRematerialisedWhenRunningAndItsDevNodeIsGone() {
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { false }, // the source's /dev node was unlinked (hidden)
                hiddenSourcePathProvider = { "/dev/input/event10" },
                mirrorRunningProvider = { true },
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )

        val result = repo.hiddenSourceDevice(resolved = emptyList(), procEntries = entries)

        assertEquals(1, result.size)
        assertEquals("/dev/input/event10", result[0].path)
        assertEquals("/dev/input/event10", result[0].hideNodePath)
        assertEquals(guidOf(ODIN_VENDOR, 0x0111), result[0].guid)
        assertFalse(result[0].isInternal)
    }

    @Test
    fun hiddenSourceNotRematerialisedWhenMirrorNotRunning() {
        // A stale persisted source (its /dev node absent) must NOT be revived while nothing runs —
        // otherwise it blocks restarting on the live node after a reconnect.
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { false },
                hiddenSourcePathProvider = { "/dev/input/event10" },
                mirrorRunningProvider = { false },
            )
        val entries =
            listOf(
                procEntry(
                    name = "8BitDo Ultimate 2C Wireless",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )

        assertTrue(repo.hiddenSourceDevice(resolved = emptyList(), procEntries = entries).isEmpty())
    }

    @Test
    fun hiddenSourceNotRematerialisedWhenDevNodeStillPresent() {
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { true }, // node present → not hidden, framework already has it
                hiddenSourcePathProvider = { "/dev/input/event10" },
                mirrorRunningProvider = { true },
            )
        val entries =
            listOf(
                procEntry(
                    name = "Pad",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )

        assertTrue(repo.hiddenSourceDevice(resolved = emptyList(), procEntries = entries).isEmpty())
    }

    @Test
    fun hiddenSourceNotRematerialisedWhenAlreadyResolved() {
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { false },
                hiddenSourcePathProvider = { "/dev/input/event10" },
                mirrorRunningProvider = { true },
            )
        val entries =
            listOf(
                procEntry(
                    name = "Pad",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
            )
        val already =
            listOf(ControllerDevice(name = "Pad", path = "/dev/input/event10", guid = "g", controllerNumber = 1))

        assertTrue(repo.hiddenSourceDevice(resolved = already, procEntries = entries).isEmpty())
    }

    @Test
    fun hiddenExtraSourcesAreListedWhileForwardedAndDropOutWhenDisconnected() {
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { false },
                hiddenSourcePathProvider = { "/dev/input/event10" },
                hiddenExtraSourcesProvider = { listOf("/dev/input/event12", "/dev/input/event14") },
                mirrorRunningProvider = { true },
            )
        val entries =
            listOf(
                procEntry(
                    name = "Pad",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event10",
                ),
                procEntry(
                    name = "Pad",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0111,
                    eventName = "event12",
                ),
            )

        val result = repo.hiddenSourceDevice(resolved = emptyList(), procEntries = entries)

        // event14 is gone from /proc: that pad disconnected, so it is not listed as present.
        assertEquals(listOf("/dev/input/event10", "/dev/input/event12"), result.map { it.path })
        assertEquals(listOf("/dev/input/event10", "/dev/input/event12"), result.map { it.hideNodePath })
    }

    @Test
    fun internalControllerHasNoQuirkTwinPath() {
        // The chosen node is itself the quirk-vendor one → there is no separate twin to hide.
        val candidate =
            ControllerCandidate(
                name = "Xbox Wireless Controller",
                vendorId = ODIN_VENDOR,
                productId = 0x0112,
                controllerNumber = 1,
                guid = "guid-xbox",
            )
        val entries =
            listOf(
                procEntry(
                    name = "Xbox Wireless Controller",
                    bus = BUS_USB,
                    vendorId = ODIN_VENDOR,
                    productId = 0x0112,
                    eventName = "event7",
                ),
            )

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames = emptySet())

        assertNull(result?.hideNodePath)
    }

    @Test
    fun unknownHandheldInternalPadIsNotClassifiedAsInternalBySignature() {
        // A non-Odin handheld: its built-in pad uses an unrecognised vendor, so no signature
        // matches and it is NOT auto-flagged internal. Such devices rely on manual selection.
        val candidate =
            ControllerCandidate(
                name = "Anbernic Gamepad",
                vendorId = 0x1234,
                productId = 0x0001,
                controllerNumber = 1,
                guid = "guid-anbernic",
            )
        val entries =
            listOf(
                procEntry(name = "Anbernic Gamepad", bus = BUS_USB, vendorId = 0x1234, productId = 0x0001),
            )

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames = emptySet())

        assertEquals("Anbernic Gamepad", result?.name)
        assertFalse(result?.isInternal == true)
    }

    @Test
    fun resolveControllerDeviceReturnsNullWhenNoCandidateMatches() {
        val candidate =
            ControllerCandidate(
                name = "Unknown Pad",
                vendorId = 0x9999,
                productId = 0x5678,
                controllerNumber = 2,
                guid = "guid-unknown",
            )
        val entries =
            listOf(
                procEntry(name = "Odin Controller", bus = BUS_USB, vendorId = ODIN_VENDOR, productId = 0x0111),
            )

        val result = repository.resolveControllerDevice(candidate, entries, mirroredNames = emptySet())

        assertNull(result)
    }

    // -- resolveInternalController -------------------------------------------

    @Test
    fun noControllerIsTakenForTheBuiltInOneWhenNoneIsRecognisedOrPicked() {
        // Guessing the first one could forward an external controller into another.
        val devices =
            listOf(
                device(name = "Anbernic Gamepad", guid = "guid-builtin"),
                device(name = "8BitDo", guid = "guid-external"),
            )

        val result = repository.resolveInternalController(devices, manualGuid = null)

        assertTrue(result.none { it.isInternal })
    }

    @Test
    fun manualPickMakesAControllerTheBuiltInOneOnUnknownDevice() {
        val devices =
            listOf(
                device(name = "Anbernic Gamepad", guid = "guid-builtin"),
                device(name = "8BitDo", guid = "guid-external"),
            )

        val result = repository.resolveInternalController(devices, manualGuid = "guid-external")

        assertTrue(result.first { it.guid == "guid-external" }.isInternal)
        assertFalse(result.first { it.guid == "guid-builtin" }.isInternal)
    }

    @Test
    fun noControllerStandsInForAPickThatIsDisconnected() {
        val devices = listOf(device(name = "Anbernic Gamepad", guid = "guid-builtin"))

        val result = repository.resolveInternalController(devices, manualGuid = "guid-gone")

        assertFalse(result.single().isInternal)
    }

    @Test
    fun signatureInternalIsUsedWhenNoManualPick() {
        // On Odin the signature internal is the default when the user has not overridden it.
        val devices =
            listOf(
                device(name = "Odin Controller", guid = "guid-odin", isInternal = true, isKnownInternal = true),
                device(name = "8BitDo", guid = "guid-external"),
            )

        val result = repository.resolveInternalController(devices, manualGuid = null)

        assertEquals(devices, result)
    }

    @Test
    fun manualPickOverridesEvenARecognisedSignatureInternal() {
        // The user can override auto-detection on Odin too, just in case it picked wrong.
        val devices =
            listOf(
                device(name = "Odin Controller", guid = "guid-odin", isInternal = true, isKnownInternal = true),
                device(name = "8BitDo", guid = "guid-external"),
            )

        val result = repository.resolveInternalController(devices, manualGuid = "guid-external")

        assertTrue(result.first { it.guid == "guid-external" }.isInternal)
        assertFalse(result.first { it.guid == "guid-odin" }.isInternal)
    }

    private fun device(
        name: String,
        guid: String,
        isInternal: Boolean = false,
        isKnownInternal: Boolean = false,
    ) = ControllerDevice(
        name = name,
        path = "/dev/input/$guid",
        guid = guid,
        controllerNumber = 0,
        handlers = emptyList(),
        isInternal = isInternal,
        isKnownInternal = isKnownInternal,
    )

    @Test
    fun mappingKeyComesFromTheRealDeviceNotTheFirmwaresTwin() {
        // The firmware republishes the pad as a 0x2020 twin and deletes the original node. Both
        // entries carry the same name; only the real one carries an identity worth keying on.
        val entries =
            listOf(
                procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b),
                procEntry("8BitDo Ultimate 2C Wireless", BUS_USB, 0x2020, 0x0111),
            )

        assertEquals(
            MappingKey("2dc8:301b"),
            repository.resolveMappingKey(entries[1], entries),
        )
    }

    @Test
    fun twoDifferentPadsGetDifferentMappingKeysDespiteSharingAGuid() {
        // The regression this exists to prevent: both twins are 2020:0111, so keying on the twin
        // would hand the second pad the first pad's mapping.
        val entries =
            listOf(
                procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b),
                procEntry("8BitDo Ultimate 2C Wireless", BUS_USB, 0x2020, 0x0111),
                procEntry("Xbox Wireless Controller", BUS_BLUETOOTH, 0x045e, 0x0b13),
                procEntry("Xbox Wireless Controller", BUS_USB, 0x2020, 0x0111),
            )

        val first = repository.resolveMappingKey(entries[1], entries)
        val second = repository.resolveMappingKey(entries[3], entries)

        assertEquals(MappingKey("2dc8:301b"), first)
        assertEquals(MappingKey("045e:0b13"), second)
    }

    @Test
    fun mappingKeyIsNullWhenOnlyTheQuirkEntryExists() {
        // The internal controller IS the quirk vendor: there is no real device behind it to key on,
        // and it is never the controller being remapped.
        val entries = listOf(procEntry("Xbox Wireless Controller", BUS_USB, 0x2020, 0x0112))

        assertNull(repository.resolveMappingKey(entries[0], entries))
    }

    // -- Retroid Pocket 5 ------------------------------------------------------
    // /proc/bus/input/devices as captured on an RP5 with a Switch Pro pad connected over Bluetooth.
    // The original node (event10) has been deleted by the firmware; only its 2022:3001 twin remains.

    private val rp5Entries =
        listOf(
            procEntry("Xbox Wireless Controller", BUS_USB, 0x2022, 0x3002, eventName = "event8"),
            procEntry("Retroid Pocket Virtual Mouse", BUS_USB, 0x2022, 0x3001, eventName = "event9"),
            procEntry("Nintendo Switch Pro Controller", BUS_BLUETOOTH, 0x057e, 0x2009, eventName = "event10"),
            procEntry("Nintendo Switch Pro Controller", BUS_USB, 0x2022, 0x3001, eventName = "event11"),
        )
    private val rp5Repository = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event10" })

    @Test
    fun rp5ExternalPadResolvesToItsTwinNotTheVirtualMouseSharingItsId() {
        val candidate =
            ControllerCandidate(
                name = "Nintendo Switch Pro Controller",
                vendorId = 0x2022,
                productId = 0x3001,
                controllerNumber = 2,
                guid = guidOf(0x2022, 0x3001),
            )

        val result =
            rp5Repository.resolveControllerDevice(
                candidate,
                rp5Entries,
                rp5Repository.computeMirroredNames(rp5Entries),
            )

        assertEquals("/dev/input/event11", result?.path)
        assertEquals("Nintendo Switch Pro Controller", result?.name)
        assertFalse(result!!.isInternal)
        assertEquals("/dev/input/event11", result.hideNodePath)
        assertEquals(MappingKey("057e:2009"), result.mappingKey)
    }

    @Test
    fun rp5BuiltInPadIsRecognisedAsInternal() {
        val candidate =
            ControllerCandidate(
                name = "Xbox Wireless Controller",
                vendorId = 0x2022,
                productId = 0x3002,
                controllerNumber = 1,
                guid = guidOf(0x2022, 0x3002),
            )

        val result =
            rp5Repository.resolveControllerDevice(
                candidate,
                rp5Entries,
                rp5Repository.computeMirroredNames(rp5Entries),
            )

        assertEquals("/dev/input/event8", result?.path)
        assertTrue(result!!.isInternal)
        assertTrue(result.isKnownInternal)
    }

    private val rp5XboxName = "Xbox Wireless Controller"
    private val rp5XboxEntries =
        rp5Entries.take(2) +
            listOf(
                procEntry(rp5XboxName, BUS_BLUETOOTH, 0x045e, 0x0b13, eventName = "event10"),
                procEntry(rp5XboxName, BUS_USB, 0x2022, 0x3001, eventName = "event11"),
            )

    @Test
    fun rp5BuiltInPadKeepsItsNodeWhenXboxPadHasTheSameName() {
        val result =
            rp5Repository.resolveControllerDevice(
                rp5XboxCandidate(0x2022, 0x3002, controllerNumber = 1),
                rp5XboxEntries,
                rp5Repository.computeMirroredNames(rp5XboxEntries),
            )

        assertEquals("/dev/input/event8", result?.path)
        assertTrue(result!!.isKnownInternal)
        assertNull(result.hideNodePath)
        assertNull(result.mappingKey)
    }

    @Test
    fun rp5XboxTwinHidesItselfInsteadOfTheSameNameBuiltInPad() {
        val result =
            rp5Repository.resolveControllerDevice(
                rp5XboxCandidate(0x2022, 0x3001, controllerNumber = 2),
                rp5XboxEntries,
                rp5Repository.computeMirroredNames(rp5XboxEntries),
            )

        assertEquals("/dev/input/event11", result?.path)
        assertFalse(result!!.isInternal)
        assertEquals("/dev/input/event11", result.hideNodePath)
        assertEquals(MappingKey("045e:0b13"), result.mappingKey)
    }

    @Test
    fun rp5XboxOriginalHidesItsTwinInsteadOfTheSameNameBuiltInPad() {
        val result =
            repository.resolveControllerDevice(
                rp5XboxCandidate(0x045e, 0x0b13, controllerNumber = 2),
                rp5XboxEntries,
                repository.computeMirroredNames(rp5XboxEntries),
            )

        assertEquals("/dev/input/event10", result?.path)
        assertEquals("/dev/input/event11", result?.hideNodePath)
    }

    @Test
    fun rp5XboxOriginalHidesItsOwnNodeNotTheBuiltInPadWhenTheTwinIsAbsent() {
        // Untwinned on a handheld that republishes pads: its own node is what games list. The
        // built-in pad shares its name and must never be the answer.
        val entries = rp5XboxEntries.dropLast(1)
        val result =
            repository.resolveControllerDevice(
                rp5XboxCandidate(0x045e, 0x0b13, controllerNumber = 2),
                entries,
                repository.computeMirroredNames(entries),
            )

        assertEquals("/dev/input/event10", result?.path)
        assertEquals("/dev/input/event10", result?.hideNodePath)
    }

    @Test
    fun untwinnedPadOnAPlainPhoneIsNotHidden() {
        // No handheld vendor anywhere: a pad's own node is simply how it is listed.
        val entries =
            listOf(procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event5"))
        val result =
            repository.resolveControllerDevice(
                ControllerCandidate("8BitDo Ultimate 2C Wireless", 0x2dc8, 0x301b, 1, "guid-8bitdo"),
                entries,
                repository.computeMirroredNames(entries),
            )

        assertEquals("/dev/input/event5", result?.path)
        assertNull(result?.hideNodePath)
    }

    // -- unlisted handhelds: hidden nodes and the remembered vendor ---------------------

    // A handheld no profile lists (vendor 0x3333) with an 8BitDo connected: the firmware deleted the
    // pad's real node (event9) and published a 0x3333 twin (event10).
    private val acmeVendor = 0x3333
    private val acmeEntries =
        listOf(
            procEntry("Acme Gamepad", BUS_USB, 0x3333, 0x0001, eventName = "event4"),
            procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event9"),
            procEntry("8BitDo Ultimate 2C Wireless", BUS_USB, 0x3333, 0x0002, eventName = "event10"),
        )
    private val acmeBuiltIn = ControllerCandidate("Acme Gamepad", 0x3333, 0x0001, 1, guidOf(0x3333, 0x0001))
    private val acmeTwin = ControllerCandidate("8BitDo Ultimate 2C Wireless", 0x3333, 0x0002, 2, guidOf(0x3333, 0x0002))

    private fun acmeRepo(
        dev: Set<String>,
        hidden: Set<String> = emptySet(),
        learned: Int? = null,
        onLearned: (Int?) -> Unit = {},
    ) = AndroidInputDeviceRepository(
        pathExists = { it in dev },
        hiddenNodesProvider = { hidden },
        learnedVendorProvider = { learned },
        onLearnedVendorChanged = onLearned,
    )

    @Test
    fun anUnlistedHandheldIsInferredFromTheFirmwaresTwin() {
        val repo = acmeRepo(dev = setOf("/dev/input/event4", "/dev/input/event10"))

        val builtIn = repo.resolveControllerDevice(acmeBuiltIn, acmeEntries, repo.computeMirroredNames(acmeEntries))
        val twin = repo.resolveControllerDevice(acmeTwin, acmeEntries, repo.computeMirroredNames(acmeEntries))

        assertTrue(builtIn!!.isKnownInternal)
        assertFalse(twin!!.isInternal)
        assertEquals("/dev/input/event10", twin.hideNodePath)
    }

    @Test
    fun aTwinTheMirrorHidStillCountsWhenInferring() {
        // Mirror running: the firmware deleted the real node and the mirror hid the twin, so neither
        // is in /dev. Knowing what the mirror hid is what keeps the twin in the picture.
        val repo = acmeRepo(dev = setOf("/dev/input/event4"), hidden = setOf("/dev/input/event10"))

        val result = repo.resolveControllerDevice(acmeBuiltIn, acmeEntries, repo.computeMirroredNames(acmeEntries))

        assertTrue(result!!.isKnownInternal)
    }

    @Test
    fun aHiddenTwinNextToALiveRealPadIsNotReadBackwards() {
        // The firmware left the real node and the mirror hid the twin. Without knowing that, the
        // pattern reads as the 8BitDo's vendor republishing a 0x3333 pad: the 8BitDo would become
        // the built-in pad.
        val dev = setOf("/dev/input/event4", "/dev/input/event9")
        val repo = acmeRepo(dev = dev, hidden = setOf("/dev/input/event10"))
        val real = ControllerCandidate("8BitDo Ultimate 2C Wireless", 0x2dc8, 0x301b, 2, guidOf(0x2dc8, 0x301b))

        val snapshot = HandheldSnapshot(acmeEntries, { it in dev }, setOf("/dev/input/event10"))
        val result = repo.resolveControllerDevice(real, acmeEntries, repo.computeMirroredNames(acmeEntries))

        assertFalse(0x2dc8 in snapshot.firmwareVendors)
        assertFalse(result!!.isInternal)
    }

    @Test
    fun theInferredVendorIsRemembered() {
        var stored: Int? = null
        val repo = acmeRepo(dev = setOf("/dev/input/event4", "/dev/input/event10"), onLearned = { stored = it })

        repo.rememberLearnedVendor(acmeEntries)

        assertEquals(acmeVendor, stored)
    }

    @Test
    fun aRememberedVendorRecognisesTheBuiltInPadWithNoExternalConnected() {
        val alone = acmeEntries.take(1)
        val repo = acmeRepo(dev = setOf("/dev/input/event4"), learned = acmeVendor)

        val result = repo.resolveControllerDevice(acmeBuiltIn, alone, repo.computeMirroredNames(alone))

        assertTrue(result!!.isKnownInternal)
    }

    @Test
    fun withoutARememberedVendorAnUnlistedBuiltInPadIsNotRecognised() {
        val alone = acmeEntries.take(1)
        val repo = acmeRepo(dev = setOf("/dev/input/event4"))

        val result = repo.resolveControllerDevice(acmeBuiltIn, alone, repo.computeMirroredNames(alone))

        assertFalse(result!!.isKnownInternal)
    }

    @Test
    fun aRememberedVendorSeenOnARealPadIsDropped() {
        // A 0x3333 pad whose node was deleted next to a live same-name node of another vendor: here
        // 0x3333 is the republished pad, so it cannot be the firmware's vendor.
        val entries =
            listOf(
                procEntry("Acme Pad", BUS_BLUETOOTH, 0x3333, 0x0009, eventName = "event9"),
                procEntry("Acme Pad", BUS_USB, 0x4444, 0x0001, eventName = "event10"),
            )
        var stored: Int? = acmeVendor
        val repo = acmeRepo(dev = setOf("/dev/input/event10"), learned = acmeVendor, onLearned = { stored = it })

        repo.rememberLearnedVendor(entries)

        // The clear pair now names 0x4444 instead.
        assertEquals(0x4444, stored)
    }

    @Test
    fun aListedVendorIsNeverRemembered() {
        assertEquals(null, nextLearnedVendor(ODIN_VENDOR, emptySet(), emptyList(), { true }))
    }

    @Test
    fun aRememberedVendorContradictedByOtherInferredVendorsIsDropped() {
        assertEquals(null, nextLearnedVendor(acmeVendor, setOf(0x4444, 0x5555), emptyList(), { true }))
    }

    // -- pads sharing one id --------------------------------------------------------------

    @Test
    fun theSecondPadSharingASerialResolvesItsOwnProcEntry() {
        val entries =
            listOf(
                procEntry("Clone Pad", BUS_USB, 0x2dc8, 0x301b, eventName = "event5"),
                procEntry("Clone Pad", BUS_USB, 0x2dc8, 0x301b, eventName = "event7"),
                procEntry("Clone Pad", BUS_USB, 0x2dc8, 0x301b, eventName = "event9"),
            )
        val model = MappingKey.of(0x2dc8, 0x301b)

        assertEquals(
            "/dev/input/event7",
            repository.realEntryFor(model.withPad("2dc8:301b/name/clone pad/2"), entries)?.path,
        )
        assertEquals(
            "/dev/input/event9",
            repository.realEntryFor(model.withPad("2dc8:301b/name/clone pad/3"), entries)?.path,
        )
        assertNull(repository.realEntryFor(model.withPad("2dc8:301b/name/clone pad/4"), entries))
    }

    // -- Nintendo layout -----------------------------------------------------------

    private fun odinBuiltIn(productId: Int) =
        repository.resolveControllerDevice(
            ControllerCandidate("Xbox Wireless Controller", ODIN_VENDOR, productId, 1, guidOf(ODIN_VENDOR, productId)),
            listOf(procEntry("Xbox Wireless Controller", BUS_USB, ODIN_VENDOR, productId, eventName = "event7")),
            emptySet(),
        )

    @Test
    fun odinBuiltInPadInNintendoModeAsksForTheSwap() {
        val result = odinBuiltIn(0x0111)

        assertTrue(result!!.isInternal)
        assertTrue(result.nintendoLayout)
    }

    @Test
    fun odinBuiltInPadInXboxModeDoesNotSwap() {
        val result = odinBuiltIn(0x0112)

        assertTrue(result!!.isInternal)
        assertFalse(result.nintendoLayout)
    }

    @Test
    fun rp5BuiltInPadHasNoNintendoLayout() {
        val result =
            rp5Repository.resolveControllerDevice(
                rp5XboxCandidate(0x2022, 0x3002, controllerNumber = 1),
                rp5XboxEntries,
                rp5Repository.computeMirroredNames(rp5XboxEntries),
            )

        assertTrue(result!!.isInternal)
        assertFalse(result.nintendoLayout)
    }

    @Test
    fun anOdinTwinWithTheNintendoIdIsNotMarkedNintendoLayout() {
        // The twin carries 0x0111 too, but it is never the target: only the built-in pad asks.
        val entries =
            listOf(
                procEntry("Xbox Wireless Controller", BUS_USB, ODIN_VENDOR, 0x0112, eventName = "event7"),
                procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event9"),
                procEntry("8BitDo Ultimate 2C Wireless", BUS_USB, ODIN_VENDOR, 0x0111, eventName = "event10"),
            )
        val repo = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event9" })
        val result =
            repo.resolveControllerDevice(
                ControllerCandidate("8BitDo Ultimate 2C Wireless", ODIN_VENDOR, 0x0111, 2, guidOf(ODIN_VENDOR, 0x0111)),
                entries,
                repo.computeMirroredNames(entries),
            )

        assertFalse(result!!.isInternal)
        assertFalse(result.nintendoLayout)
    }

    @Test
    fun rp5BuiltInPadDoesNotFallBackToTheSameNameXboxPad() {
        val entries = rp5XboxEntries.drop(1)
        val result =
            rp5Repository.resolveControllerDevice(
                rp5XboxCandidate(0x2022, 0x3002, controllerNumber = 1),
                entries,
                rp5Repository.computeMirroredNames(entries),
            )

        assertNull(result)
    }

    // -- stable identity (favourite) -------------------------------------------

    // Captured from an Odin 2 Portal with an 8BitDo Ultimate 2C on its 2.4 GHz dongle, through a hub.
    private val dongleBlocks =
        listOf(
            """
            I: Bus=0003 Vendor=2dc8 Product=301c Version=0111
            N: Name="8BitDo 8BitDo Ultimate 2C Wireless Controller"
            P: Phys=usb-xhci-hcd.2.auto-1.2.1/input0
            S: Sysfs=/devices/platform/soc/a600000.ssusb/xhci-hcd.2.auto/usb1/1-1/1-1.2/1-1.2.1/1-1.2.1:1.0/0003:2DC8:301C.002B/input/input240
            U: Uniq=AABBCCDD01
            H: Handlers=event9 cpufreq
            """.trimIndent(),
            """
            I: Bus=0003 Vendor=2020 Product=0111 Version=0000
            N: Name="8BitDo 8BitDo Ultimate 2C Wireless Controller"
            P: Phys=
            S: Sysfs=/devices/virtual/input/input241
            U: Uniq=
            H: Handlers=event10 cpufreq
            """.trimIndent(),
        )

    @Test
    fun parseProcInputBlockReadsUniqPhysAndInputNumber() {
        val (real, twin) = dongleBlocks.map { repository.parseProcInputBlock(it)!! }

        assertEquals("AABBCCDD01", real.uniq)
        assertEquals("usb-xhci-hcd.2.auto-1.2.1/input0", real.phys)
        assertEquals(240, real.inputNumber)
        assertEquals("", twin.uniq)
        assertEquals("", twin.phys)
        assertEquals(241, twin.inputNumber)
    }

    @Test
    fun stableIdOfATwinIsTheRealPadsSerial() {
        val entries = dongleBlocks.map { repository.parseProcInputBlock(it)!! }

        assertEquals("uniq/aabbccdd01", repository.resolveStableId(entries[1], entries))
    }

    @Test
    fun stableIdFallsBackToThePortThenToTheModel() {
        val noSerial = stableEntry("Pad", 0x1234, 0x0001, input = 10, phys = "usb-1.2/input0")
        val nothing = stableEntry("Pad", 0x1234, 0x0001, input = 12)

        assertEquals("1234:0001/phys/usb-1.2/input0", repository.resolveStableId(noSerial, listOf(noSerial)))
        assertEquals("1234:0001/name/pad", repository.resolveStableId(nothing, listOf(nothing)))
    }

    @Test
    fun twoIdenticalPadsEachGetTheirOwnRealPadsIdentity() {
        val entries =
            listOf(
                stableEntry("Pro Controller", 0x057e, 0x2009, input = 69, uniq = "aa:aa"),
                stableEntry("Pro Controller", ODIN_VENDOR, 0x0111, input = 70),
                stableEntry("Pro Controller", 0x057e, 0x2009, input = 71, uniq = "bb:bb"),
                stableEntry("Pro Controller", ODIN_VENDOR, 0x0111, input = 72),
            )

        assertEquals("uniq/aa:aa", repository.resolveStableId(entries[1], entries))
        assertEquals("uniq/bb:bb", repository.resolveStableId(entries[3], entries))
    }

    @Test
    fun twoIdenticalPadsResolveToTwoDevicesInsteadOfOne() {
        val entries =
            listOf(
                stableEntry("Pro Controller", 0x057e, 0x2009, input = 69, uniq = "aa:aa", event = "event20"),
                stableEntry("Pro Controller", ODIN_VENDOR, 0x0111, input = 70, event = "event21"),
                stableEntry("Pro Controller", 0x057e, 0x2009, input = 71, uniq = "bb:bb", event = "event22"),
                stableEntry("Pro Controller", ODIN_VENDOR, 0x0111, input = 72, event = "event23"),
            )
        // As on the Odin: the real pads' nodes are gone, only the twins are in /dev.
        val repo = AndroidInputDeviceRepository(pathExists = { it.endsWith("event21") || it.endsWith("event23") })
        val candidates =
            listOf(2, 3).map {
                ControllerCandidate("Pro Controller", ODIN_VENDOR, 0x0111, it, guidOf(ODIN_VENDOR, 0x0111))
            }

        val devices = repo.resolveControllerDevices(candidates, entries, repo.computeMirroredNames(entries))

        assertEquals(listOf("/dev/input/event21", "/dev/input/event23"), devices.map { it.path })
        assertEquals(listOf("uniq/aa:aa", "uniq/bb:bb"), devices.map { it.stableId })
    }

    // Measured with an 8BitDo and a GameSir connected: the firmware twinned only the GameSir and left
    // the 8BitDo on its real node, which games then listed despite the mirror reading it.
    @Test
    fun anUntwinnedPadOnTheOdinHidesItsOwnRealNode() {
        val entries =
            listOf(
                stableEntry("Xbox Wireless Controller", ODIN_VENDOR, 0x0112, input = 7, event = "event7"),
                stableEntry("GameSir-Tegenaria Lite", ODIN_VENDOR, 0x0111, input = 287, event = "event9"),
                stableEntry("8BitDo Ultimate 2C", 0x2dc8, 0x301c, input = 292, uniq = "aabbccdd01", event = "event13"),
            )
        val candidate = ControllerCandidate("8BitDo Ultimate 2C", 0x2dc8, 0x301c, 2, guidOf(0x2dc8, 0x301c))

        val result = repository.resolveControllerDevice(candidate, entries, repository.computeMirroredNames(entries))

        assertEquals("/dev/input/event13", result?.path)
        assertEquals("/dev/input/event13", result?.hideNodePath)
    }

    // Captured on a docked RP6 (2026-12-22): two 8BitDo N30 Pro 2 pads in the same mode, ending in
    // the same two address bytes. The firmware twinned the first (input9 -> input10) but not the
    // one paired after it (input16), which stays on its own node.
    private val rp6SameModeEntries =
        listOf(
            stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7, event = "event7"),
            stableEntry("8BitDo N30 Pro 2", 0x2dc8, 0x2865, input = 9, uniq = "aa:bb:cc:22:00:01", event = "event9"),
            stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 10, event = "event10"),
            stableEntry("8BitDo N30 Pro 2", 0x2dc8, 0x2865, input = 16, uniq = "aa:bb:cc:11:00:01", event = "event12"),
        )

    @Test
    fun anUntwinnedPadNeverHidesTheOtherSameNamePadsTwin() {
        val repo =
            AndroidInputDeviceRepository(pathExists = {
                it.endsWith("event7") ||
                    it.endsWith("event10") ||
                    it.endsWith("event12")
            })
        val candidates =
            listOf(
                ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 2, guidOf(0x2022, 0x3001)),
                ControllerCandidate("8BitDo N30 Pro 2", 0x2dc8, 0x2865, 3, guidOf(0x2dc8, 0x2865)),
            )

        val devices =
            repo.resolveControllerDevices(
                candidates,
                rp6SameModeEntries,
                repo.computeMirroredNames(rp6SameModeEntries),
            )

        val twinned = devices.single { it.path == "/dev/input/event10" }
        val untwinned = devices.single { it.path == "/dev/input/event12" }
        assertEquals("/dev/input/event10", twinned.hideNodePath)
        assertEquals("uniq/aa:bb:cc:22:00:01", twinned.stableId)
        assertEquals("/dev/input/event12", untwinned.hideNodePath)
        assertEquals("uniq/aa:bb:cc:11:00:01", untwinned.stableId)
    }

    @Test
    fun aPadWithNoIdsIsMatchedByItsNameOnly() {
        val entries =
            listOf(
                procEntry("Other", BUS_BLUETOOTH, 0, 0, eventName = "event20"),
                procEntry("Plain Pad", BUS_BLUETOOTH, 0, 0, eventName = "event21"),
            )
        val found =
            repository.resolveControllerDevice(
                ControllerCandidate("Plain Pad", 0, 0, 2, "g"),
                entries,
                emptySet(),
            )
        assertEquals("/dev/input/event21", found?.path)
        val vendorOnly = ControllerCandidate("Missing", 0x2dc8, 0, 2, "g")
        val vendorEntries = listOf(procEntry("Other", BUS_BLUETOOTH, 0x2dc8, 0, eventName = "event22"))
        assertNull(repository.resolveControllerDevice(vendorOnly, vendorEntries, emptySet()))
    }

    @Test
    fun anotherPadOfTheSameModelIsNotTakenForThisOne() {
        val entries = listOf(stableEntry("Pad", 0x2dc8, 0x301b, input = 20, uniq = "aa:aa"))

        fun resolve(uniq: String) =
            repository.resolveControllerDevice(
                ControllerCandidate("Pad", 0x2dc8, 0x301b, 2, "g", uniqueId = uniq),
                entries,
                emptySet(),
            )
        assertNull(resolve("bb:bb"))
        assertEquals("/dev/input/event20", resolve("AA:AA")?.path)
    }

    @Test
    fun theNodeWithThePadsOwnIdsIsPreferredToOneThatOnlySharesItsName() {
        val entries =
            listOf(
                procEntry("Pad", BUS_BLUETOOTH, 0x2dc8, 0x9999, eventName = "event23"),
                procEntry("Pad", BUS_BLUETOOTH, 0x045e, 0x301b, eventName = "event24"),
                procEntry("Pad", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event25"),
            )
        val found =
            repository.resolveControllerDevice(ControllerCandidate("Pad", 0x2dc8, 0x301b, 2, "g"), entries, emptySet())
        assertEquals("/dev/input/event25", found?.path)
    }

    private fun resolvePath(
        candidate: ControllerCandidate,
        vararg entries: AndroidInputDeviceRepository.ProcInputEntry,
    ) = repository.resolveControllerDevice(candidate, entries.toList(), emptySet())?.path

    @Test
    fun aPadIsMatchedByItsIdsWhenTheKernelNamesItDifferently() {
        val entry = procEntry("Kernel Name", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event30")
        assertEquals(entry.path, resolvePath(ControllerCandidate("Android Name", 0x2dc8, 0x301b, 2, "g"), entry))
        val noVendor = procEntry("Kernel Name", BUS_BLUETOOTH, 0, 0x301b, eventName = "event31")
        assertNull(resolvePath(ControllerCandidate("Android Name", 0, 0x301b, 2, "g"), noVendor))
    }

    @Test
    fun aPadsNameIsMatchedWhateverItsCase() {
        val entry = procEntry("PLAIN pad", BUS_BLUETOOTH, 0x2dc8, 0x9999, eventName = "event30")
        assertEquals(entry.path, resolvePath(ControllerCandidate("Plain Pad", 0x2dc8, 0x301b, 2, "g"), entry))
    }

    @Test
    fun amongNodesThatOnlyShareAPadsNameTheLikeliestIsChosen() {
        val candidate = ControllerCandidate("Pad", 0x2dc8, 0x301b, 2, "g")
        val otherBus = 0x06

        fun entry(
            bus: Int,
            event: Int,
            vendor: Int = 0x045e,
            product: Int = 1,
        ) = procEntry("Pad", bus, vendor, product, eventName = "event$event")
        // Each wrong choice comes first, with the lower event number.
        val bluetooth = entry(BUS_BLUETOOTH, 9)
        assertEquals("Bluetooth first", bluetooth.path, resolvePath(candidate, entry(BUS_USB, 5), bluetooth))
        val usb = entry(BUS_USB, 9)
        assertEquals("then USB", usb.path, resolvePath(candidate, entry(otherBus, 5), usb))
        val external = entry(otherBus, 9)
        val builtIn = entry(BUS_USB, 5, ODIN_VENDOR, 0x0112)
        assertEquals("the built-in pad last", external.path, resolvePath(candidate, builtIn, external))
        val lower = entry(BUS_BLUETOOTH, 5)
        assertEquals("then the lower number", lower.path, resolvePath(candidate, bluetooth, lower))
    }

    @Test
    fun anExternalPadIsNeverGivenTheReservedBuiltInNodeSharingItsName() {
        val onlyBuiltIn = rp5XboxEntries.take(2)
        val external = rp5XboxCandidate(0x045e, 0x0b13, controllerNumber = 2)
        assertNull(rp5Repository.resolveControllerDevice(external, onlyBuiltIn, emptySet()))
    }

    private fun stableEntry(
        name: String,
        vendorId: Int,
        productId: Int,
        input: Int,
        uniq: String = "",
        phys: String = "",
        event: String = "event$input",
    ) = AndroidInputDeviceRepository.ProcInputEntry(
        name = name,
        handlers = listOf(event),
        path = "/dev/input/$event",
        eventName = event,
        bus = BUS_USB,
        vendorId = vendorId,
        productId = productId,
        phys = phys,
        uniq = uniq,
        inputNumber = input,
    )

    private fun rp5XboxCandidate(
        vendorId: Int,
        productId: Int,
        controllerNumber: Int,
    ) = ControllerCandidate(rp5XboxName, vendorId, productId, controllerNumber, guidOf(vendorId, productId))

    // -- Retroid Pocket 6 ------------------------------------------------------
    // /proc/bus/input/devices captured on a real RP6 (eng.RP6.20260616) with an Xbox pad over
    // Bluetooth. The built-in pad is "Retroid Pocket Controller" on 2022:3001, the SAME id as the
    // virtual mouse and the republished twin of the external pad (the event9 original is deleted).

    private val rp6Entries =
        listOf(
            procEntry("Retroid Pocket Virtual Mouse", BUS_USB, 0x2022, 0x3001, eventName = "event8"),
            procEntry("Retroid Pocket Controller", BUS_USB, 0x2022, 0x3001, eventName = "event7"),
            procEntry("Xbox Wireless Controller", BUS_BLUETOOTH, 0x045e, 0x02e0, eventName = "event9"),
            procEntry("Xbox Wireless Controller", BUS_USB, 0x2022, 0x3001, eventName = "event10"),
        )
    private val rp6Repository = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event9" })

    private fun rp6Resolve(
        name: String,
        vendorId: Int,
        productId: Int,
        controllerNumber: Int,
    ) = rp6Repository.resolveControllerDevice(
        ControllerCandidate(name, vendorId, productId, controllerNumber, guidOf(vendorId, productId)),
        rp6Entries,
        rp6Repository.computeMirroredNames(rp6Entries),
    )

    // Captured on a docked RP6 (2026-12-22) with one 8BitDo in each mode. The firmware republished
    // the 2dc8 pad (event9 deleted, twin event10) but not the 045e one, and the mirror hid both
    // event10 (Controller 2) and event11 (Controller 1).
    private val rp6TwoModeEntries =
        listOf(
            procEntry("Retroid Pocket Controller", BUS_USB, 0x2022, 0x3001, eventName = "event7"),
            procEntry("8BitDo N30 Pro 2", BUS_BLUETOOTH, 0x2dc8, 0x2865, eventName = "event9"),
            procEntry("8BitDo N30 Pro 2", BUS_USB, 0x2022, 0x3001, eventName = "event10"),
            procEntry("8BitDo N30 Pro 2", BUS_BLUETOOTH, 0x045e, 0x02e0, eventName = "event11"),
        )
    private val rp6TwoModeDev = setOf("/dev/input/event7")
    private val rp6TwoModeHidden = setOf("/dev/input/event10", "/dev/input/event11")

    @Test
    fun aPadTheMirrorHidIsNotTakenForAFirmwareTwinOnAListedHandheld() {
        val snapshot = HandheldSnapshot(rp6TwoModeEntries, { it in rp6TwoModeDev }, rp6TwoModeHidden)
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { it in rp6TwoModeDev },
                hiddenNodesProvider = { rp6TwoModeHidden },
            )

        assertTrue(snapshot.inferredVendors.isEmpty())
        assertFalse(snapshot.isFirmwareVendor(0x045e))
        assertEquals(
            MappingKey.of(0x045e, 0x02e0),
            repo.resolveMappingKey(rp6TwoModeEntries.single { it.eventName == "event11" }, rp6TwoModeEntries),
        )
    }

    @Test
    fun aVendorRememberedInErrorIsDroppedOnAListedHandheld() {
        var stored: Int? = 0x045e
        val repo =
            AndroidInputDeviceRepository(
                pathExists = { it in rp6TwoModeDev },
                hiddenNodesProvider = { rp6TwoModeHidden },
                learnedVendorProvider = { stored },
                onLearnedVendorChanged = { stored = it },
            )

        repo.rememberLearnedVendor(rp6TwoModeEntries)

        assertEquals(null, stored)
    }

    @Test
    fun rp6BuiltInPadIsRecognisedAsInternalDespiteSharingItsIdWithTheTwin() {
        val result = rp6Resolve("Retroid Pocket Controller", 0x2022, 0x3001, controllerNumber = 2)

        assertEquals("/dev/input/event7", result?.path)
        assertTrue(result!!.isKnownInternal)
        assertNull(result.hideNodePath)
    }

    @Test
    fun rp6ExternalTwinIsNotInternalAndHidesItself() {
        val result = rp6Resolve("Xbox Wireless Controller", 0x2022, 0x3001, controllerNumber = 1)

        assertEquals("/dev/input/event10", result?.path)
        assertFalse(result!!.isInternal)
        assertEquals("/dev/input/event10", result.hideNodePath)
        assertEquals(MappingKey("045e:02e0"), result.mappingKey)
    }

    @Test
    fun twoSameNameRp6PadsKeepDistinctStableIds() {
        // Both 8BitDo pads twinned: real nodes gone from /dev, MACs still on the Bluetooth entries.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Virtual Mouse", 0x2022, 0x3001, input = 8),
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 9,
                    uniq = "aa:bb:cc:a1:b2:c3",
                    event = "event9",
                ),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 10, event = "event10"),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 11,
                    uniq = "aa:bb:cc:d4:e5:f6",
                    event = "event11",
                ),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 12, event = "event12"),
            )
        val repo =
            AndroidInputDeviceRepository(
                pathExists = {
                    it == "/dev/input/event7" ||
                        it == "/dev/input/event8" ||
                        it == "/dev/input/event10" ||
                        it == "/dev/input/event12"
                },
            )
        val candidates =
            listOf(
                ControllerCandidate("Retroid Pocket Controller", 0x2022, 0x3001, 1, guidOf(0x2022, 0x3001)),
                ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 2, guidOf(0x2022, 0x3001)),
                ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 3, guidOf(0x2022, 0x3001)),
            )
        val devices =
            repo
                .resolveControllerDevices(candidates, entries, repo.computeMirroredNames(entries))
                .filter { !it.isInternal }

        assertEquals(listOf("/dev/input/event10", "/dev/input/event12"), devices.map { it.path })
        assertEquals(listOf("uniq/aa:bb:cc:a1:b2:c3", "uniq/aa:bb:cc:d4:e5:f6"), devices.map { it.stableId })
        assertEquals(
            listOf(
                MappingKey("2dc8:2865/uniq/aa:bb:cc:a1:b2:c3"),
                MappingKey("2dc8:2865/uniq/aa:bb:cc:d4:e5:f6"),
            ),
            devices.map { it.mappingKey },
        )
    }

    @Test
    fun mixedTwinnedAndUntwinnedSameNamePadsDoNotShareOneMac() {
        // One 8BitDo stays on its real node and the other is republished.
        // The surviving real pad must keep its own MAC, and the other pad must not inherit it.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Virtual Mouse", 0x2022, 0x3001, input = 8),
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 9,
                    uniq = "aa:bb:cc:a1:b2:c3",
                    event = "event9",
                ),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 10,
                    uniq = "aa:bb:cc:d4:e5:f6",
                    event = "event10",
                ),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 11, event = "event11"),
            )
        val repo = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event10" })
        val candidates =
            listOf(
                ControllerCandidate("8BitDo N30 Pro 2", 0x2dc8, 0x2865, 2, guidOf(0x2dc8, 0x2865)),
                ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 3, guidOf(0x2022, 0x3001)),
            )
        val devices = repo.resolveControllerDevices(candidates, entries, repo.computeMirroredNames(entries))

        assertEquals(2, devices.size)
        assertEquals(2, devices.map { it.stableId }.toSet().size)
        assertTrue(devices.any { it.stableId == "uniq/aa:bb:cc:a1:b2:c3" })
        assertTrue(devices.any { it.stableId == "uniq/aa:bb:cc:d4:e5:f6" })
    }

    @Test
    fun twoSameNamePadsWithOneTwinEachKeepTheirOwnId() {
        // Read off an RP6 with two N30 Pro 2s: the firmware twinned the first and left the second on
        // its own node, and the first's real node may or may not still be in /dev.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7, event = "event7"),
                stableEntry("Retroid Pocket Virtual Mouse", 0x2022, 0x3001, input = 8, event = "event8"),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 37,
                    uniq = "aa:bb:cc:11:00:01",
                    event = "event9",
                ).copy(bus = BUS_BLUETOOTH),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 38, event = "event10"),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 39,
                    uniq = "aa:bb:cc:22:00:01",
                    event = "event11",
                ).copy(bus = BUS_BLUETOOTH),
            )
        val twin = ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 2, guidOf(0x2022, 0x3001))
        val real = ControllerCandidate("8BitDo N30 Pro 2", 0x2dc8, 0x2865, 3, guidOf(0x2dc8, 0x2865))
        for (exists in listOf(true, false)) {
            val repo = AndroidInputDeviceRepository(pathExists = { exists || it != "/dev/input/event9" })
            for (order in listOf(listOf(twin, real), listOf(real, twin))) {
                val ids =
                    repo
                        .resolveControllerDevices(order, entries, repo.computeMirroredNames(entries))
                        .associate { it.path to it.stableId }
                assertEquals("uniq/aa:bb:cc:22:00:01", ids["/dev/input/event11"])
                assertEquals("uniq/aa:bb:cc:11:00:01", ids[if (exists) "/dev/input/event9" else "/dev/input/event10"])
            }
        }
    }

    @Test
    fun aFrameworkPadKeepsItsOwnNodeWhenTheOtherSameNamePadIsListedFirstInProc() {
        // Both real 8BitDos are in /proc; Android lists the twin and the second pad.
        // Matching the second pad by name alone hands it the first pad's node.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7, event = "event7"),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 107,
                    uniq = "aa:bb:cc:11:00:01",
                    event = "event9",
                ).copy(bus = BUS_BLUETOOTH),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 108, event = "event10"),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 109,
                    uniq = "aa:bb:cc:22:00:01",
                    event = "event11",
                ).copy(bus = BUS_BLUETOOTH),
            )
        val repo = AndroidInputDeviceRepository(pathExists = { true })
        val devices =
            repo.resolveControllerDevices(
                listOf(
                    ControllerCandidate(
                        "8BitDo N30 Pro 2",
                        0x2022,
                        0x3001,
                        3,
                        guidOf(0x2022, 0x3001),
                        path = "/dev/input/event10",
                    ),
                    ControllerCandidate(
                        "8BitDo N30 Pro 2",
                        0x2dc8,
                        0x2865,
                        2,
                        guidOf(0x2dc8, 0x2865),
                        uniqueId = "aa:bb:cc:22:00:01",
                        path = "/dev/input/event11",
                    ),
                ),
                entries,
                repo.computeMirroredNames(entries),
            )
        assertEquals("uniq/aa:bb:cc:22:00:01", devices.single { it.path == "/dev/input/event11" }.stableId)
        assertEquals("uniq/aa:bb:cc:11:00:01", devices.single { it.path == "/dev/input/event10" }.stableId)
        assertEquals(
            "aa:bb:cc:22:00:01",
            repo.realEntryFor(MappingKey("2dc8:2865/uniq/aa:bb:cc:22:00:01"), entries)?.uniq,
        )
    }

    @Test
    fun aTwinDoesNotStealTheMacOfASameNamePadThatIsStillOnItsOwnNode() {
        // RP6 firmware deletes the twinned pad's original /proc entry. One same-name pad can stay
        // on its real node. Pairing the leftover twin to that surviving pad gives both the same MAC.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Virtual Mouse", 0x2022, 0x3001, input = 8),
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7),
                stableEntry(
                    "8BitDo N30 Pro 2",
                    0x2dc8,
                    0x2865,
                    input = 9,
                    uniq = "aa:bb:cc:a1:b2:c3",
                    event = "event9",
                ),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 10, event = "event10"),
            )
        val repo = AndroidInputDeviceRepository(pathExists = { true })
        val candidates =
            listOf(
                ControllerCandidate("8BitDo N30 Pro 2", 0x2dc8, 0x2865, 2, guidOf(0x2dc8, 0x2865)),
                ControllerCandidate("8BitDo N30 Pro 2", 0x2022, 0x3001, 3, guidOf(0x2022, 0x3001)),
            )
        val devices = repo.resolveControllerDevices(candidates, entries, repo.computeMirroredNames(entries))

        assertEquals(
            listOf("uniq/aa:bb:cc:a1:b2:c3"),
            devices.filter { it.path == "/dev/input/event9" }.map { it.stableId },
        )
        assertEquals(2, devices.map { it.stableId }.toSet().size)
        assertEquals(
            listOf("2022:3001/name/8bitdo n30 pro 2/2"),
            devices.filter { it.path == "/dev/input/event10" }.map { it.stableId },
        )
    }

    @Test
    fun sameNamePadsInDifferentModesEachKeepTheirOwnMappingKey() {
        // Two N30 Pro 2s, one in 8BitDo mode and one in Xbox mode, each with its firmware twin. Keyed
        // by name alone, both twins took whichever real pad was listed first and its button layout.
        val entries =
            listOf(
                stableEntry("Retroid Pocket Controller", 0x2022, 0x3001, input = 7),
                stableEntry("8BitDo N30 Pro 2", 0x2dc8, 0x2865, input = 9, uniq = "aa:bb:cc:a1:b2:c3"),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 10),
                stableEntry("8BitDo N30 Pro 2", 0x045e, 0x02e0, input = 11, uniq = "aa:bb:cc:d4:e5:f6"),
                stableEntry("8BitDo N30 Pro 2", 0x2022, 0x3001, input = 12),
            )
        val repo = AndroidInputDeviceRepository(pathExists = { true })

        assertEquals(MappingKey("2dc8:2865"), repo.resolveMappingKey(entries[1], entries))
        assertEquals(MappingKey("2dc8:2865"), repo.resolveMappingKey(entries[2], entries))
        assertEquals(MappingKey("045e:02e0"), repo.resolveMappingKey(entries[3], entries))
        assertEquals(MappingKey("045e:02e0"), repo.resolveMappingKey(entries[4], entries))
    }

    @Test
    fun sameNamePadsWithoutAMacKeepTheirIdsAcrossAReconnect() {
        // Neither pad reports a MAC or a port, so both resolve to the model and name. The kernel gives
        // both new input numbers on reconnect; the ids a slot was saved against must not move.
        val repo = AndroidInputDeviceRepository(pathExists = { true })

        fun idsFor(
            first: Int,
            second: Int,
        ): List<String?> {
            val entries =
                listOf(
                    stableEntry("Generic Pad", 0x1234, 0x5678, input = first, event = "event20"),
                    stableEntry("Generic Pad", 0x1234, 0x5678, input = second, event = "event21"),
                )
            val candidates =
                listOf(
                    ControllerCandidate("Generic Pad", 0x1234, 0x5678, 2, guidOf(0x1234, 0x5678)),
                    ControllerCandidate("Generic Pad", 0x1234, 0x5678, 3, guidOf(0x1234, 0x5678)),
                )
            return repo
                .resolveControllerDevices(candidates, entries, repo.computeMirroredNames(entries))
                .sortedBy { it.path }
                .map { it.stableId }
        }

        val before = idsFor(first = 30, second = 31)
        val after = idsFor(first = 52, second = 53)

        assertEquals(listOf("1234:5678/name/generic pad", "1234:5678/name/generic pad/2"), before)
        assertEquals(before, after)
    }

    @Test
    fun rp6InternalPadStaysInternalWhenAndroidNumbersTheExternalPadFirst() {
        val internal = rp6Resolve("Retroid Pocket Controller", 0x2022, 0x3001, controllerNumber = 2)!!
        val external = rp6Resolve("Xbox Wireless Controller", 0x2022, 0x3001, controllerNumber = 1)!!

        val resolved = rp6Repository.resolveInternalController(listOf(external, internal), null)

        assertEquals("/dev/input/event7", resolved.single { it.isInternal }.path)
    }

    @Test
    fun aManualBuiltInPickFollowsTheSavedStableId() {
        val internal = rp6Resolve("Retroid Pocket Controller", 0x2022, 0x3001, controllerNumber = 2)!!
        val external = rp6Resolve("Xbox Wireless Controller", 0x2022, 0x3001, controllerNumber = 1)!!
        assertEquals(internal.guid, external.guid)

        val byId =
            rp6Repository.resolveInternalController(
                listOf(external, internal),
                internal.guid,
                internal.stableId,
            )
        assertEquals("/dev/input/event7", byId.single { it.isInternal }.path)

        val twinPick =
            rp6Repository.resolveInternalController(
                listOf(external, internal),
                external.guid,
                external.stableId,
            )
        assertEquals("/dev/input/event10", twinPick.single { it.isInternal }.path)
    }

    // -- Profiles from one table ----------------------------------------------

    @Test
    fun rp5TwinIsNotTakenForAnRp6BuiltInPadEvenWithoutARealNamesake() {
        // 2022:3001 is the RP6's built-in id but an RP5 twin. Should the real entry's name differ
        // from the twin's, the RP6 name rule alone would call the twin built-in. The RP5's reserved
        // 3002 being present says which handheld this is, so the twin is not.
        val entries =
            listOf(
                procEntry("Xbox Wireless Controller", BUS_USB, 0x2022, 0x3002, eventName = "event8"),
                procEntry("Pro Controller", BUS_BLUETOOTH, 0x057e, 0x2009, eventName = "event10"),
                procEntry("Nintendo Switch Pro Controller", BUS_USB, 0x2022, 0x3001, eventName = "event11"),
            )
        val result =
            rp5Repository.resolveControllerDevice(
                ControllerCandidate("Nintendo Switch Pro Controller", 0x2022, 0x3001, 2, guidOf(0x2022, 0x3001)),
                entries,
                rp5Repository.computeMirroredNames(entries),
            )

        assertEquals("/dev/input/event11", result?.path)
        assertFalse(result!!.isInternal)
    }

    @Test
    fun everyProfileDescribesTheBuiltInPadOfOneVendor() {
        HANDHELD_PROFILES.forEach { profile ->
            assertTrue(profile.name, profile.vendorId != 0)
            assertTrue(profile.name, profile.builtInPadProductIds.isNotEmpty())
        }
        assertTrue(HANDHELD_PROFILES.single { it.name == "Retroid Pocket 5" }.builtInIdIsReserved)
        assertFalse(HANDHELD_PROFILES.single { it.name == "Retroid Pocket 6" }.builtInIdIsReserved)
        assertFalse(HANDHELD_PROFILES.single { it.name.startsWith("AYN Odin") }.builtInIdIsReserved)
    }

    // -- Unlisted handheld ----------------------------------------------------
    // A handheld with no profile that behaves like the others: it republishes the external pad under
    // its own vendor (0x1234 here) and deletes the original node.

    private val unlistedEntries =
        listOf(
            procEntry("Anbernic Gamepad", BUS_USB, 0x1234, 0x0001, eventName = "event5"),
            procEntry("8BitDo Ultimate 2C Wireless", BUS_BLUETOOTH, 0x2dc8, 0x301b, eventName = "event6"),
            procEntry("8BitDo Ultimate 2C Wireless", BUS_USB, 0x1234, 0x0001, eventName = "event7"),
        )
    private val unlistedRepository = AndroidInputDeviceRepository(pathExists = { it != "/dev/input/event6" })

    @Test
    fun onlyTheRp6IsTrustedToPassAPadsCodesThroughToItsTwin() {
        fun passes(entries: List<AndroidInputDeviceRepository.ProcInputEntry>) =
            HandheldSnapshot(entries, pathExists = { true }).twinPassesCodesThrough
        assertTrue(passes(rp6Entries))
        assertFalse(passes(rp5Entries))
        assertFalse(passes(unlistedEntries))
    }

    @Test
    fun unlistedHandheldRepublishingAPadIsInferred() {
        assertEquals(setOf(0x1234), inferredFirmwareVendors(unlistedEntries) { it != "/dev/input/event6" })
    }

    @Test
    fun aPhoneWithABluetoothPadIsNotTakenForAHandheld() {
        // Same names, but the pad's own node is still there: nothing was republished.
        assertTrue(inferredFirmwareVendors(unlistedEntries) { true }.isEmpty())
    }

    @Test
    fun unlistedHandheldBuiltInPadIsDetectedWhenAPadIsRepublished() {
        val mirrored = unlistedRepository.computeMirroredNames(unlistedEntries)
        val internal =
            unlistedRepository.resolveControllerDevice(
                ControllerCandidate("Anbernic Gamepad", 0x1234, 0x0001, 2, guidOf(0x1234, 0x0001)),
                unlistedEntries,
                mirrored,
            )!!
        val external =
            unlistedRepository.resolveControllerDevice(
                ControllerCandidate("8BitDo Ultimate 2C Wireless", 0x1234, 0x0001, 1, guidOf(0x1234, 0x0001)),
                unlistedEntries,
                mirrored,
            )!!

        assertTrue(internal.isKnownInternal)
        assertFalse(external.isInternal)
        assertEquals("/dev/input/event7", external.path)
        assertEquals(MappingKey("2dc8:301b"), external.mappingKey)
        // Android numbered the external pad first; the built-in pad is still the internal one.
        val resolved = unlistedRepository.resolveInternalController(listOf(external, internal), null)
        assertEquals("/dev/input/event5", resolved.single { it.isInternal }.path)
    }

    private fun procEntry(
        name: String,
        bus: Int,
        vendorId: Int,
        productId: Int,
        eventName: String = "event${entrySequence++}",
    ) = AndroidInputDeviceRepository.ProcInputEntry(
        name = name,
        handlers = listOf(eventName),
        path = "/dev/input/$eventName",
        eventName = eventName,
        bus = bus,
        vendorId = vendorId,
        productId = productId,
    )

    private var entrySequence = 0

    @Test
    fun nodeUniqsTellsATwinFromTheRealPadBehindIt() {
        val proc =
            """
            I: Bus=0005 Vendor=2dc8 Product=301b Version=0001
            N: Name="Pad"
            S: Sysfs=/devices/virtual/misc/uhid/input/input69
            U: Uniq=aa:bb:cc:22:00:01
            H: Handlers=event9

            I: Bus=0003 Vendor=2022 Product=3001 Version=0000
            N: Name="Pad"
            S: Sysfs=/devices/virtual/input/input70
            U: Uniq=
            H: Handlers=event10
            """.trimIndent()
        val repo = AndroidInputDeviceRepository(shell = RecordingShell(readResult = { proc }))

        assertEquals(
            mapOf("/dev/input/event9" to "aa:bb:cc:22:00:01", "/dev/input/event10" to ""),
            repo.nodeUniqs(),
        )
    }
}
