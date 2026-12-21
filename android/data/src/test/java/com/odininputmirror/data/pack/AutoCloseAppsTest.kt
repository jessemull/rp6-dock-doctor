package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCloseAppsTest {
    private val own: (String) -> Boolean = { it.startsWith("com.jessemull.rp6dockdoctor") }

    @Test
    fun packsComeFirstAsSuggestionsThenOtherAppsByName() {
        val apps =
            autoCloseCandidates(
                launchable =
                    listOf(
                        app("org.zeta.game", "Zeta"),
                        app("com.retroarch", "RetroArch"),
                        app("org.alpha.emu", "alpha"),
                    ),
                packs = listOf(pack("com.retroarch", "RetroArch"), pack("org.ppsspp.ppsspp", "PPSSPP")),
                homePackages = emptySet(),
                excluded = own,
            )

        assertEquals(listOf("com.retroarch", "org.alpha.emu", "org.zeta.game"), apps.map { it.pack.packageName })
        assertEquals(listOf(true, false, false), apps.map { it.suggested })
    }

    @Test
    fun anOtherAppOnlyGetsClosed() {
        val pack =
            autoCloseCandidates(
                listOf(app("org.alpha.emu", "Alpha")),
                emptyList(),
                emptySet(),
                own,
            ).single().pack

        assertEquals("Alpha", pack.displayName)
        assertEquals(listOf(HookAction("forceStop", packageName = "@package")), pack.dockHooks)
        assertEquals(pack.dockHooks, pack.undockHooks)
        assertTrue(pack.restartOnDock && pack.restartOnUndock)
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
                packs = emptyList(),
                homePackages = setOf("com.retroid.launcher"),
                excluded = own,
            )

        assertTrue(apps.isEmpty())
    }

    @Test
    fun aPackForASystemAppIsStillSuggested() {
        val apps =
            autoCloseCandidates(
                listOf(app("com.retroarch", "RetroArch", system = true)),
                listOf(pack("com.retroarch", "RetroArch")),
                emptySet(),
                own,
            )
        assertTrue(apps.single().suggested)
    }

    @Test
    fun aPackWhoseAppIsNotInstalledIsLeftOut() {
        val apps = autoCloseCandidates(emptyList(), listOf(pack("com.retroarch", "RetroArch")), emptySet(), own)
        assertFalse(apps.any { it.pack.packageName == "com.retroarch" })
    }

    private fun app(
        packageName: String,
        label: String,
        system: Boolean = false,
    ) = LaunchableApp(packageName, label, system)

    private fun pack(
        packageName: String,
        name: String,
    ) = EmulatorPack(
        id = packageName,
        displayName = name,
        packageName = packageName,
        platforms = "Multi-system",
        restartOnDock = true,
        restartOnUndock = true,
        dockHooks = listOf(HookAction("forceStop", packageName = "@package")),
        undockHooks = listOf(HookAction("forceStop", packageName = "@package")),
    )
}
