package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidMirrorSettingsWritesTest {
    private val repository = AndroidMirrorSettingsRepository(MemorySharedPreferences(), MemorySharedPreferences())

    private fun settings() = repository.getSettings()

    @Test
    fun aHandPickedBuiltInPadIsStoredAndClearedWhole() {
        repository.setManualInternalController("guid", "id")
        assertEquals("guid", settings().manualInternalGuid)
        assertEquals("id", settings().manualInternalId)

        repository.setManualInternalController("guid", null)
        assertNull(settings().manualInternalId)

        repository.setManualInternalController(null, "ignored")
        assertNull(settings().manualInternalGuid)
        assertNull(settings().manualInternalId)
    }

    @Test
    fun aHandPickedExternalPadIsStoredAndClearedWhole() {
        repository.setManualExternalController("guid", "Pad", "id")
        assertEquals("id", settings().manualExternalId)

        repository.setManualExternalController("guid", "", null)
        assertNull(settings().manualExternalId)

        repository.setManualExternalController(null, "Pad", "id")
        assertNull(settings().manualExternalId)
    }

    @Test
    fun eachLiveOptionAsksTheDaemonToReadAgain() {
        val before = settings().configGeneration

        repository.setComboHoldKillAppEnabled(true)
        repository.setSelectL1BackEnabled(true)
        repository.setVirtualMouseEnabled(true)
        repository.bumpConfigGeneration()

        assertEquals(before + 4, settings().configGeneration)
        assertTrue(settings().comboHoldKillApp)
    }

    @Test
    fun listsAndSwitchesAreReadBackAsWritten() {
        repository.setHookPackageNames(listOf("com.example.a", "com.example.b"))
        repository.setAutoCloseAppNames(listOf("com.example.a"))
        repository.setSystemExtrasEnabled(true)
        repository.setEnabledSystemExtraIds(listOf("one", "two"))
        repository.setSetupCompleted(true)
        repository.setMasterEnabled(false)

        with(settings()) {
            assertEquals(listOf("com.example.a", "com.example.b"), hookPackageNames)
            assertEquals(listOf("com.example.a"), autoCloseAppNames)
            assertTrue(systemExtrasEnabled)
            assertEquals(listOf("one", "two"), enabledSystemExtraIds)
            assertTrue(setupCompleted)
            assertFalse(masterEnabled)
        }
    }
}
