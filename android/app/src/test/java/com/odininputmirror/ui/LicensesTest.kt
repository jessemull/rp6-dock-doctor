package com.odininputmirror.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LicensesTest {
    private val shipped = readLicenses(RuntimeEnvironment.getApplication())

    @Test
    fun everyBundledComponentsLicenceTravelsWithTheApp() {
        listOf("gamepad-asset-pack", "inter", "gamecontrollerdb").forEach { component ->
            val licence = File("../../third-party/$component/LICENSE.txt").readText().trim()
            assertTrue(component, shipped.contains(licence))
        }
        // The app's own licence has to reach whoever is handed the APK.
        assertTrue("GPL", shipped.contains(File("../../LICENSE").readText().trim()))
        assertFalse(shipped.contains("PromptFont"))
    }
}
