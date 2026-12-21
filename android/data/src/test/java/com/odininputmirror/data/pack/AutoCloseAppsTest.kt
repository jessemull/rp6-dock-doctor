package com.odininputmirror.data.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCloseAppsTest {
    private val own: (String) -> Boolean = { it.startsWith("com.jessemull.rp6dockdoctor") }

    @Test
    fun installedAppsAreOfferedByName() {
        val apps =
            autoCloseCandidates(
                launchable =
                    listOf(
                        app("org.zeta.game", "Zeta"),
                        app("com.retroarch", "RetroArch"),
                        app("org.alpha.emu", "alpha"),
                        app("org.alpha.emu", "alpha"),
                    ),
                homePackages = emptySet(),
                excluded = own,
            )

        assertEquals(listOf("org.alpha.emu", "com.retroarch", "org.zeta.game"), apps.map { it.packageName })
    }

    @Test
    fun aBlankLabelFallsBackToThePackageName() {
        val app = autoCloseCandidates(listOf(app("org.alpha.emu", "")), emptySet(), own).single()
        assertEquals("org.alpha.emu", app.label)
    }

    @Test
    fun systemAppsTheHomeScreenAndThisAppAreNeverOffered() {
        val apps =
            autoCloseCandidates(
                launchable =
                    listOf(
                        app("com.android.settings", "Settings", system = true),
                        app("com.retroid.launcher", "Launcher"),
                        app("com.jessemull.rp6dockdoctor", "RP6 Dock Doctor"),
                        app("com.jessemull.rp6dockdoctor.debug", "RP6 Dock Doctor Debug"),
                        app("not a package; rm -rf /", "Bad"),
                    ),
                homePackages = setOf("com.retroid.launcher"),
                excluded = own,
            )

        assertTrue(apps.isEmpty())
    }

    private fun app(
        packageName: String,
        label: String,
        system: Boolean = false,
    ) = LaunchableApp(packageName, label, system)
}
