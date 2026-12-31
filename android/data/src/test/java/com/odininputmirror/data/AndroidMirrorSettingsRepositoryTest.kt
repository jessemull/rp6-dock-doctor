package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AndroidMirrorSettingsRepositoryTest {
    private val runtimePrefs = MemorySharedPreferences()

    private fun repo(prefs: android.content.SharedPreferences) = AndroidMirrorSettingsRepository(prefs, runtimePrefs)

    @Test
    fun migratesFavoriteAndPriorityIntoSlotsAndDropsTheLegacyKeys() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putString(LEGACY_KEY_FAVORITE_EXTERNAL_ID, "uniq/p1")
            .putString(LEGACY_KEY_PAD_PRIORITY_IDS, "uniq/p2\nuniq/p3")
            .apply()

        val settings = repo(prefs).getSettings()

        assertEquals(listOf("uniq/p1", "uniq/p2", "uniq/p3", ""), settings.controllerSlotIds)
        assertEquals("uniq/p1", settings.favoriteExternalId)
        assertEquals(listOf("uniq/p2", "uniq/p3"), settings.padPriorityIds)
        assertTrue(prefs.contains(KEY_CONTROLLER_SLOT_IDS))
        assertFalse(prefs.contains(LEGACY_KEY_FAVORITE_EXTERNAL_ID))
        assertFalse(prefs.contains(LEGACY_KEY_PAD_PRIORITY_IDS))
        assertEquals(3, prefs.getInt(KEY_SCHEMA_VERSION, 0))
    }

    @Test
    fun writingSlotsNeverWritesTheLegacyKeys() {
        val prefs = MemorySharedPreferences()
        repo(prefs).setControllerSlotIds(listOf("uniq/p1", "uniq/p2", "", ""), listOf("P1", "P2", "", ""))

        assertFalse(prefs.contains(LEGACY_KEY_FAVORITE_EXTERNAL_ID))
        assertFalse(prefs.contains(LEGACY_KEY_PAD_PRIORITY_IDS))
    }

    @Test
    fun migrationMovesTheLaunchRecordToTheRuntimeFile() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putString(KEY_SOURCE, "/dev/input/event9")
            .putBoolean(KEY_EXPECTED_RUNNING, true)
            .putLong(KEY_STARTED_AT, 42L)
            .putBoolean(KEY_HOME_AS_BACK, true)
            .apply()

        assertTrue(repo(prefs).getSettings().homeAsBack)

        val runtime = AndroidMirrorRuntimeRepository(runtimePrefs).getRuntime()
        assertEquals("/dev/input/event9", runtime.source)
        assertTrue(runtime.expectedRunning)
        assertEquals(42L, runtime.startedAt)
        assertFalse(prefs.contains(KEY_SOURCE))
        assertFalse(prefs.contains(KEY_EXPECTED_RUNNING))
        assertFalse(prefs.contains(KEY_STARTED_AT))
    }

    @Test
    fun aChangeDuringAReadIsNeverPairedWithItsOwnGeneration() {
        val stored = MemorySharedPreferences()
        val writer = repo(stored)
        writer.getSettings()
        var changed = false
        val prefs =
            object : android.content.SharedPreferences by stored {
                // Another thread stores a change right after this one read the old value.
                override fun getBoolean(
                    key: String?,
                    defValue: Boolean,
                ): Boolean =
                    stored.getBoolean(key, defValue).also {
                        if (key == KEY_VIRTUAL_MOUSE && !changed) {
                            changed = true
                            writer.setVirtualMouseEnabled(true)
                        }
                    }
            }

        val read = repo(prefs).getSettings()

        assertFalse(read.virtualMouse)
        assertTrue(read.configGeneration < writer.getSettings().configGeneration)
    }

    @Test
    fun aNewInstallHasBackAndHomeOnAndTheirSwitchesPersist() {
        val prefs = MemorySharedPreferences()
        val repo = repo(prefs)

        assertTrue(repo.getSettings().selectL1Back)
        assertTrue(repo.getSettings().selectR1Home)
        assertFalse(repo.getSettings().homeAsBack)
        assertFalse(repo.getSettings().virtualMouse)

        repo.setSelectL1BackEnabled(false)
        repo.setSelectR1HomeEnabled(false)

        assertFalse(repo(prefs).getSettings().selectL1Back)
        assertFalse(repo(prefs).getSettings().selectR1Home)
    }

    @Test
    fun aFreshFileIsStampedCurrentWithoutMigrating() {
        val prefs = MemorySharedPreferences()

        assertTrue(repo(prefs).isSchemaSupported())
        assertEquals(3, prefs.getInt(KEY_SCHEMA_VERSION, 0))
    }

    @Test
    fun aSwitchThatCannotBeSavedIsReported() {
        val prefs = MemorySharedPreferences()
        val repo = repo(prefs)
        repo.setMasterEnabled(true)
        prefs.commitFails = true

        assertThrows(IOException::class.java) { repo.setMasterEnabled(false) }
    }

    @Test
    fun bluetoothReconnectStartsOnAndOffIsSaved() {
        val prefs = MemorySharedPreferences()

        assertTrue(repo(prefs).getSettings().bluetoothReconnect)

        repo(prefs).setBluetoothReconnectEnabled(false)

        assertFalse(repo(prefs).getSettings().bluetoothReconnect)
    }

    @Test
    fun theDockDelaysAreSavedWithinTheirLimits() {
        val prefs = MemorySharedPreferences()
        val repo = repo(prefs)

        repo.setConnectDebounceMs(60_000L)
        repo.setDisconnectDebounceMs(-1L)

        assertEquals(5_000L, prefs.getLong("connect_debounce_ms", -2L))
        assertEquals(0L, prefs.getLong("disconnect_debounce_ms", -2L))
    }

    @Test
    fun aLongerDelaySavedByAnEarlierVersionReadsAsTheLimit() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putLong("connect_debounce_ms", 999_999L)
            .putLong("disconnect_debounce_ms", 999_999L)
            .apply()

        val settings = repo(prefs).getSettings()

        assertEquals(5_000L, settings.connectDebounceMs)
        assertEquals(5_000L, settings.disconnectDebounceMs)
    }

    @Test
    fun aNewerSchemaIsReadButNeverWritten() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putInt(KEY_SCHEMA_VERSION, 99)
            .putBoolean(KEY_HOME_AS_BACK, true)
            .putString(KEY_SOURCE, "/dev/input/event9")
            .apply()
        val repo = repo(prefs)

        assertFalse(repo.isSchemaSupported())
        assertTrue(repo.getSettings().homeAsBack)
        repo.setHomeAsBackEnabled(false)
        repo.setSetupCompleted(true)

        assertTrue(prefs.getBoolean(KEY_HOME_AS_BACK, false))
        assertFalse(prefs.contains(KEY_SETUP_COMPLETED))
        assertEquals("/dev/input/event9", prefs.getString(KEY_SOURCE, null))
        assertEquals(99, prefs.getInt(KEY_SCHEMA_VERSION, 0))
    }

    @Test
    fun resetGetsOutOfANewerSchema() {
        val prefs = MemorySharedPreferences()
        prefs.edit().putInt(KEY_SCHEMA_VERSION, 99).apply()
        val repo = repo(prefs)

        repo.resetToDefaults()

        assertTrue(repo.isSchemaSupported())
        assertEquals(3, prefs.getInt(KEY_SCHEMA_VERSION, 0))
        repo.setSetupCompleted(true)
        assertTrue(repo.getSettings().setupCompleted)
    }

    @Test
    fun writingSlotsClearsLeftoverManualPick() {
        val repo = repo(MemorySharedPreferences())
        repo.setManualExternalController("guid", "Pad", "uniq/manual")
        repo.setControllerSlotIds(listOf("", "uniq/p2", "", ""), listOf("", "P2", "", ""))

        val settings = repo.getSettings()
        assertEquals(listOf("", "uniq/p2", "", ""), settings.controllerSlotIds)
        assertNull(settings.manualExternalId)
        assertNull(settings.favoriteExternalId)
    }

    @Test
    fun corruptSlotStringNormalizesToFourSlots() {
        val prefs = MemorySharedPreferences()
        prefs.edit().putString(KEY_CONTROLLER_SLOT_IDS, "only-one").apply()
        val repo = repo(prefs)

        assertEquals(listOf("only-one", "", "", ""), repo.getSettings().controllerSlotIds)
        assertEquals("only-one", ControllerSlots.playerOneId(repo.getSettings().controllerSlotIds))
    }

    @Test
    fun setupCompletedPersists() {
        val repo = repo(MemorySharedPreferences())
        assertFalse(repo.getSettings().setupCompleted)
        repo.setSetupCompleted(true)
        assertTrue(repo.getSettings().setupCompleted)
    }

    @Test
    fun missingNamesKeySeedsPlayerOneFromFavoriteName() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putString(KEY_CONTROLLER_SLOT_IDS, "uniq/p1\n\n\n")
            .putString(KEY_FAVORITE_EXTERNAL_NAME, "Pad One")
            .apply()

        assertEquals("Pad One", repo(prefs).getSettings().controllerSlotNames[0])
    }

    @Test
    fun migratingConfiguredSlotsClearsLeftoverManualPick() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putString(LEGACY_KEY_FAVORITE_EXTERNAL_ID, "uniq/p1")
            .putString(KEY_MANUAL_EXTERNAL_GUID, "guid")
            .putString(KEY_MANUAL_EXTERNAL_NAME, "Pad")
            .putString(KEY_MANUAL_EXTERNAL_ID, "uniq/manual")
            .apply()

        val settings = repo(prefs).getSettings()

        assertEquals(listOf("uniq/p1", "", "", ""), settings.controllerSlotIds)
        assertNull(settings.manualExternalId)
        assertNull(settings.manualExternalGuid)
        assertNull(prefs.getString(KEY_MANUAL_EXTERNAL_ID, null))
    }

    @Test
    fun emptySlotsKeepTheManualPick() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putString(KEY_MANUAL_EXTERNAL_GUID, "guid")
            .putString(KEY_MANUAL_EXTERNAL_ID, "uniq/manual")
            .apply()

        val settings = repo(prefs).getSettings()

        assertEquals(ControllerSlots.empty(), settings.controllerSlotIds)
        assertEquals("uniq/manual", settings.manualExternalId)
    }

    @Test
    fun schema3TurnsAStoredTvPadOverrideIntoMyControllerAndDropsTheOldKeys() {
        val prefs = schema2(LEGACY_KEY_AUTO_MIRROR_ENABLED to false, LEGACY_KEY_MANUAL_MODE_OVERRIDE to "TvPad")

        assertEquals(DockController.External, repo(prefs).getSettings().dockController)
        assertEquals(3, prefs.getInt(KEY_SCHEMA_VERSION, 0))
        for (key in listOf(
            LEGACY_KEY_AUTO_MIRROR_ENABLED,
            LEGACY_KEY_MANUAL_MODE_OVERRIDE,
            LEGACY_KEY_RUMBLE_ENABLED,
            LEGACY_KEY_RUMBLE_STRENGTH,
        )) {
            assertFalse(key, prefs.contains(key))
        }
    }

    @Test
    fun schema3TurnsAStoredHandheldOverrideIntoTheRetroidsButtons() {
        val prefs = schema2(LEGACY_KEY_AUTO_MIRROR_ENABLED to true, LEGACY_KEY_MANUAL_MODE_OVERRIDE to "Handheld")

        assertEquals(DockController.BuiltIn, repo(prefs).getSettings().dockController)
    }

    @Test
    fun schema3FollowsAutomaticForwardingWithoutAnOverride() {
        assertEquals(
            DockController.BuiltIn,
            repo(schema2(LEGACY_KEY_AUTO_MIRROR_ENABLED to false)).getSettings().dockController,
        )
        assertEquals(DockController.External, repo(schema2()).getSettings().dockController)
    }

    @Test
    fun theDockControllerChoiceIsSaved() {
        val prefs = MemorySharedPreferences()
        repo(prefs).setDockController(DockController.BuiltIn)

        assertEquals(DockController.BuiltIn, repo(prefs).getSettings().dockController)
    }

    private fun schema2(vararg values: Pair<String, Any>): MemorySharedPreferences {
        val prefs = MemorySharedPreferences()
        val edit = prefs.edit().putInt(KEY_SCHEMA_VERSION, 2)
        edit.putBoolean(LEGACY_KEY_RUMBLE_ENABLED, true).putInt(LEGACY_KEY_RUMBLE_STRENGTH, 60)
        for ((key, value) in values) {
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is String -> edit.putString(key, value)
            }
        }
        edit.apply()
        return prefs
    }

    @Test
    fun aLiveOptionWriteAdvancesConfigGeneration() {
        val prefs = MemorySharedPreferences()
        val repo = repo(prefs)
        assertEquals(0L, repo.getSettings().configGeneration)

        repo.setHomeAsBackEnabled(true)

        assertTrue(repo.getSettings().homeAsBack)
        assertEquals(1L, repo.getSettings().configGeneration)
    }

    @Test
    fun autoCloseNamesFallBackToLegacyHookPackages() {
        val prefs = MemorySharedPreferences()
        prefs
            .edit()
            .putInt(
                KEY_SCHEMA_VERSION,
                3,
            ).putString(KEY_HOOK_PACKAGE_NAMES, "com.retroarch\norg.ppsspp.ppsspp")
            .apply()

        assertEquals(
            listOf("com.retroarch", "org.ppsspp.ppsspp"),
            repo(prefs).getSettings().autoCloseAppNames,
        )
    }

    @Test
    fun resetToDefaultsClearsSettingsSlotsAndProfiles() {
        val prefs = MemorySharedPreferences()
        val repo = repo(prefs)
        repo.setSetupCompleted(true)
        repo.setDockController(DockController.BuiltIn)
        repo.setControllerSlotIds(listOf("uniq/aa", "", "", ""), listOf("Pad", "", "", ""))
        repo.setHomeAsBackEnabled(true)
        prefs.edit().putString("profile_v1_045e:02e0", "v1").apply()

        repo.resetToDefaults()

        assertEquals(MirrorSettings(masterEnabled = false), repo.getSettings())
        assertFalse(prefs.contains("profile_v1_045e:02e0"))
    }

    @Test
    fun selectR1KeepsTheSwitchItHadWhenItClosedTheApp() {
        val prefs = MemorySharedPreferences()
        prefs.edit().putBoolean("combo_hold_kill_app", false).apply()
        assertFalse(repo(prefs).getSettings().selectR1Home)

        repo(prefs).setSelectR1HomeEnabled(true)
        assertTrue(repo(prefs).getSettings().selectR1Home)
    }

    @Test
    fun selectR1TurnedOffStaysOffWhateverTheOldSwitchSaid() {
        val prefs = MemorySharedPreferences()
        prefs.edit().putBoolean("combo_hold_kill_app", true).apply()
        repo(prefs).setSelectR1HomeEnabled(false)
        assertFalse(repo(prefs).getSettings().selectR1Home)
    }
}
