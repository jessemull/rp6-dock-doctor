package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MirrorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MirrorViewModelStateTest {
    @Test
    fun savedExternalIsNotTakenFromARecycledEventPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val recycled = device("Other pad", "/dev/input/event9", "other", number = 1)
        val (_, external) = displayedControllers(
            status(source = "/dev/input/event9", sourceGuid = "saved-guid"),
            listOf(local, recycled),
        )
        assertEquals("Waiting for external controller", external?.name)
        assertEquals("", external?.path)
    }

    @Test
    fun savedExternalMatchesGuidWhenTheEventPathMoved() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val saved = device("Saved pad", "/dev/input/event11", "saved-guid", number = 1)
        val (_, external) = displayedControllers(
            status(source = "/dev/input/event9", sourceGuid = "saved-guid"),
            listOf(local, saved),
        )
        assertEquals("Saved pad", external?.name)
        assertEquals("/dev/input/event11", external?.path)
    }

    @Test
    fun savedExternalPrefersStableIdOverGuidAndPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val saved = device(
            name = "Saved pad",
            path = "/dev/input/event11",
            guid = "other-guid",
            number = 1,
            stableId = "uniq/aa",
        )
        val (_, external) = displayedControllers(
            status(source = "/dev/input/event9", sourceGuid = "saved-guid", manualExternalId = "uniq/aa"),
            listOf(local, saved),
        )
        assertEquals("Saved pad", external?.name)
    }

    @Test
    fun absentManualPickDoesNotFallBackToWhateverOwnsTheOldPath() {
        val local = device("Built-in", "/dev/input/event5", "builtin", internal = true, number = 1)
        val recycled = device("Other pad", "/dev/input/event9", "other", number = 2)
        val (_, external) = displayedControllers(
            status(source = "/dev/input/event9", sourceGuid = "saved-guid", manualExternalGuid = "saved-guid"),
            listOf(local, recycled),
        )
        assertNull(external)
    }

    @Test
    fun failedUnpinRestoresTheManualStableId() {
        val previous = MirrorUiState(
            favoriteExternalId = "uniq/aa",
            favoriteExternalName = "Pad",
            manualExternalGuid = "guid-1",
            manualExternalName = "Pad",
            manualExternalId = "uniq/aa",
        )
        val cleared = previous.copy(
            favoriteExternalId = null,
            favoriteExternalName = null,
            manualExternalGuid = null,
            manualExternalName = null,
            manualExternalId = null,
            busy = true,
        )
        val restored = cleared.restoreFavoriteAfterFailedUnpin(previous, "disk full")
        assertEquals("uniq/aa", restored.favoriteExternalId)
        assertEquals("Pad", restored.favoriteExternalName)
        assertEquals("guid-1", restored.manualExternalGuid)
        assertEquals("Pad", restored.manualExternalName)
        assertEquals("uniq/aa", restored.manualExternalId)
        assertEquals("disk full", restored.message)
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
        comboHoldKillApp = false,
        virtualMouse = false,
        autoMirrorEnabled = true,
        docked = true,
        manualInternalGuid = null,
        manualExternalGuid = manualExternalGuid,
        manualExternalId = manualExternalId,
    )
}
