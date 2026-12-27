package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LearnedHandheldStoreTest {
    @Test
    fun theFirmwareVendorSurvivesAReloadAndClears() {
        val prefs = MemorySharedPreferences()
        LearnedHandheldStore(prefs).setFirmwareVendor(0x2022)

        assertEquals(0x2022, LearnedHandheldStore(prefs).firmwareVendor())

        LearnedHandheldStore(prefs).setFirmwareVendor(null)
        assertNull(LearnedHandheldStore(prefs).firmwareVendor())
    }
}
