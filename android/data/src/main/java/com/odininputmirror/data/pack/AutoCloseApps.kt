package com.odininputmirror.data.pack

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** An installed app the user can add to Auto-Close. */
data class AutoCloseApp(
    val packageName: String,
    val label: String,
)

/** A launchable app as the package manager reports it. */
internal data class LaunchableApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

/**
 * User-installed launchable apps, by name. System apps, the home screen and [excluded] packages
 * (this app) are never offered, so they can never be force-stopped.
 */
internal fun autoCloseCandidates(
    launchable: List<LaunchableApp>,
    homePackages: Set<String>,
    excluded: (String) -> Boolean,
): List<AutoCloseApp> =
    launchable
        .asSequence()
        .filter { !it.isSystem }
        .filter { it.packageName !in homePackages && !excluded(it.packageName) }
        .filter { PACKAGE_NAME.matches(it.packageName) }
        .distinctBy { it.packageName }
        .map { AutoCloseApp(it.packageName, it.label.ifBlank { it.packageName }) }
        .sortedBy { it.label.lowercase() }
        .toList()

/**
 * Launchable apps (LAUNCHER and HOME `<queries>` entries in the manifest, no QUERY_ALL_PACKAGES). Never lists
 * this app or the home screen. The `<queries>` entries are in the app module's manifest, which this
 * module's lint cannot see.
 */
@SuppressLint("QueryPermissionsNeeded")
fun autoCloseApps(
    packageManager: PackageManager,
    ownPackage: String,
): List<AutoCloseApp> {
    val launchable =
        packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { info ->
                val app = info.activityInfo.applicationInfo
                LaunchableApp(
                    packageName = info.activityInfo.packageName,
                    label = info.loadLabel(packageManager).toString(),
                    isSystem =
                        app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
                )
            }
    val home =
        packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
            .toSet()
    val ownFamily = ownPackage.removeSuffix(".debug")
    return autoCloseCandidates(launchable, home) {
        it == ownFamily || it.startsWith("$ownFamily.")
    }
}
