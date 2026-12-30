package com.odininputmirror.data.pack

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** [autoCloseApps] against a package manager, as the screen and the dock hooks call it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoCloseAppsPackageManagerTest {
    private val packageManager = RuntimeEnvironment.getApplication().packageManager

    private fun install(
        pkg: String,
        label: String = pkg,
        appFlags: Int = 0,
        category: String = Intent.CATEGORY_LAUNCHER,
    ) {
        val app =
            ApplicationInfo().apply {
                packageName = pkg
                flags = appFlags
                nonLocalizedLabel = label
            }
        shadowOf(packageManager).installPackage(
            PackageInfo().apply {
                packageName = pkg
                applicationInfo = app
            },
        )
        shadowOf(packageManager).addActivityIfNotPresent(ComponentName(pkg, "$pkg.Main"))
        shadowOf(packageManager).addIntentFilterForActivity(
            ComponentName(pkg, "$pkg.Main"),
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(category)
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )
    }

    private fun offered(ownPackage: String) = autoCloseApps(packageManager, ownPackage).map { it.packageName }

    @Test
    fun userAppsAreOfferedByLabel() {
        install("com.example.zeta", "alpha")
        install("com.example.alpha", "Zeta")

        assertEquals(
            listOf(AutoCloseApp("com.example.zeta", "alpha"), AutoCloseApp("com.example.alpha", "Zeta")),
            autoCloseApps(packageManager, OWN),
        )
    }

    @Test
    fun systemAppsAreNeverOfferedUpdatedOrNot() {
        install("com.example.game")
        install("com.android.settings", appFlags = ApplicationInfo.FLAG_SYSTEM)
        install("com.android.browser", appFlags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)
        install(
            "com.android.store",
            appFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
        )

        assertEquals(listOf("com.example.game"), offered(OWN))
    }

    @Test
    fun theHomeScreenIsNeverOfferedEvenWhenTheUserInstalledIt() {
        install("com.example.launcher")
        install("com.example.launcher.home", category = Intent.CATEGORY_HOME)
        // The same package is both a launcher entry and the home screen.
        shadowOf(packageManager).addIntentFilterForActivity(
            ComponentName("com.example.launcher", "com.example.launcher.Main"),
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )
        install("com.example.game")

        assertEquals(listOf("com.example.game"), offered(OWN))
    }

    @Test
    fun thisAppIsNeverOfferedByEitherBuild() {
        install(OWN)
        install("$OWN.debug")
        install("com.example.game")

        assertEquals(listOf("com.example.game"), offered(OWN))
        assertEquals(listOf("com.example.game"), offered("$OWN.debug"))
    }

    private companion object {
        const val OWN = "com.odininputmirror"
    }
}
