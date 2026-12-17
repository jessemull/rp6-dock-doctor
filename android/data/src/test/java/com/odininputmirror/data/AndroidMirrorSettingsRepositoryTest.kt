package com.odininputmirror.data

import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PadMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidMirrorSettingsRepositoryTest {
    @Test
    fun migratesFavoriteAndPriorityIntoSlots() {
        val prefs = MemorySharedPreferences()
        prefs.edit()
            .putString("favorite_external_id", "uniq/p1")
            .putString("pad_priority_ids", "uniq/p2\nuniq/p3")
            .apply()
        val repo = AndroidMirrorSettingsRepository(prefs)

        val settings = repo.getSettings()
        assertEquals(listOf("uniq/p1", "uniq/p2", "uniq/p3", ""), settings.controllerSlotIds)
        assertEquals("uniq/p1", settings.favoriteExternalId)
        repo.persistMigrations()
        assertTrue(prefs.contains(KEY_CONTROLLER_SLOT_IDS))
    }

    @Test
    fun writingSlotsClearsLeftoverManualPick() {
        val prefs = MemorySharedPreferences()
        val repo = AndroidMirrorSettingsRepository(prefs)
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
        val repo = AndroidMirrorSettingsRepository(prefs)

        assertEquals(listOf("only-one", "", "", ""), repo.getSettings().controllerSlotIds)
        assertEquals("only-one", ControllerSlots.playerOneId(repo.getSettings().controllerSlotIds))
    }

    @Test
    fun setupCompletedPersists() {
        val repo = AndroidMirrorSettingsRepository(MemorySharedPreferences())
        assertFalse(repo.getSettings().setupCompleted)
        repo.setSetupCompleted(true)
        assertTrue(repo.getSettings().setupCompleted)
    }

    @Test
    fun missingNamesKeySeedsPlayerOneFromFavoriteName() {
        val prefs = MemorySharedPreferences()
        prefs.edit()
            .putString(KEY_CONTROLLER_SLOT_IDS, "uniq/p1\n\n\n")
            .putString(KEY_FAVORITE_EXTERNAL_NAME, "Pad One")
            .apply()
        val repo = AndroidMirrorSettingsRepository(prefs)

        assertEquals("Pad One", repo.getSettings().controllerSlotNames[0])
    }

    @Test
    fun migratingConfiguredSlotsClearsLeftoverManualPick() {
        val prefs = MemorySharedPreferences()
        prefs.edit()
            .putString(KEY_FAVORITE_EXTERNAL_ID, "uniq/p1")
            .putString(KEY_MANUAL_EXTERNAL_GUID, "guid")
            .putString(KEY_MANUAL_EXTERNAL_NAME, "Pad")
            .putString(KEY_MANUAL_EXTERNAL_ID, "uniq/manual")
            .apply()
        val repo = AndroidMirrorSettingsRepository(prefs)

        val settings = repo.getSettings()
        assertEquals(listOf("uniq/p1", "", "", ""), settings.controllerSlotIds)
        assertNull(settings.manualExternalId)
        assertNull(settings.manualExternalGuid)
        repo.persistMigrations()
        assertNull(prefs.getString(KEY_MANUAL_EXTERNAL_ID, null))
    }

    @Test
    fun emptySlotsKeepTheManualPick() {
        val prefs = MemorySharedPreferences()
        prefs.edit()
            .putString(KEY_MANUAL_EXTERNAL_GUID, "guid")
            .putString(KEY_MANUAL_EXTERNAL_ID, "uniq/manual")
            .apply()
        val repo = AndroidMirrorSettingsRepository(prefs)

        val settings = repo.getSettings()
        assertEquals(ControllerSlots.empty(), settings.controllerSlotIds)
        assertEquals("uniq/manual", settings.manualExternalId)
    }

    @Test
    fun resetToDefaultsClearsSlotsProfilesAndReopensSetup() {
        val prefs = MemorySharedPreferences()
        val repo = AndroidMirrorSettingsRepository(prefs)
        repo.setSetupCompleted(true)
        repo.setManualModeOverride(PadMode.Handheld)
        repo.setControllerSlotIds(listOf("uniq/aa", "", "", ""), listOf("Pad", "", "", ""))
        repo.setRumbleEnabled(false)
        repo.setHomeAsBackEnabled(true)
        prefs.edit().putString("profile_v1_045e:02e0", "v1").apply()

        repo.resetToDefaults()

        val settings = repo.getSettings()
        assertEquals(MirrorSettings(), settings)
        assertFalse(prefs.contains("profile_v1_045e:02e0"))
    }
}
