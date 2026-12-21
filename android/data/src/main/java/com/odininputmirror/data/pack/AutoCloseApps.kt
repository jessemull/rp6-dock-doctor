package com.odininputmirror.data.pack

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction

/** An app the Auto-Close tab offers. [suggested] apps come from a bundled emulator pack. */
data class AutoCloseApp(
    val pack: EmulatorPack,
    val suggested: Boolean,
)

/** A launchable app as the package manager reports it. */
internal data class LaunchableApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

/**
 * Bundled packs whose app is launchable come first, as suggestions. Every other user-installed
 * launchable app gets a pack that only closes it. System apps without a pack, the home screen and
 * [excluded] packages (this app) are never offered, so they can never be force-stopped.
 */
internal fun autoCloseCandidates(
    launchable: List<LaunchableApp>,
    packs: List<EmulatorPack>,
    homePackages: Set<String>,
    excluded: (String) -> Boolean,
): List<AutoCloseApp> {
    val byPackage = launchable.associateBy { it.packageName }
    val suggested =
        packs
            .filter { it.packageName in byPackage && it.packageName !in homePackages && !excluded(it.packageName) }
            .sortedBy { it.displayName.lowercase() }
            .map { AutoCloseApp(it, suggested = true) }
    val packed = suggested.map { it.pack.packageName }.toSet()
    val others =
        launchable
            .asSequence()
            .filter { it.packageName !in packed && !it.isSystem }
            .filter { it.packageName !in homePackages && !excluded(it.packageName) }
            .filter { PACKAGE_NAME.matches(it.packageName) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .map { AutoCloseApp(closeOnlyPack(it), suggested = false) }
            .toList()
    return suggested + others
}

internal fun closeOnlyPack(app: LaunchableApp): EmulatorPack {
    val close = listOf(HookAction("forceStop", packageName = "@package"))
    return EmulatorPack(
        id = "app:${app.packageName}",
        displayName = app.label.ifBlank { app.packageName },
        packageName = app.packageName,
        platforms = "",
        restartOnDock = true,
        restartOnUndock = true,
        dockHooks = close,
        undockHooks = close,
    )
}

/**
 * Launchable apps (one `<queries>` intent entry in the manifest, no QUERY_ALL_PACKAGES) matched
 * against the bundled emulator packs. Never lists this app or the home screen. The `<queries>` entries
 * are in the app module's manifest, which this module's lint cannot see.
 */
@SuppressLint("QueryPermissionsNeeded")
fun autoCloseApps(
    packageManager: PackageManager,
    loader: PackLoader,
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
    return autoCloseCandidates(launchable, loader.loadEmulatorPacks(), home) {
        it == ownFamily || it.startsWith("$ownFamily.")
    }
}
