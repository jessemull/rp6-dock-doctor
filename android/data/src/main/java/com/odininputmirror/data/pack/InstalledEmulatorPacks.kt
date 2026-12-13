package com.odininputmirror.data.pack

import android.content.pm.PackageManager
import com.odininputmirror.domain.pack.EmulatorPack

/** Installed apps intersected with emulator packs from assets — the only discovery path in code. */
fun installedEmulatorPacks(
    packageManager: PackageManager,
    loader: PackLoader,
): List<EmulatorPack> {
    val installed = packageManager.getInstalledPackages(0).map { it.packageName }.toSet()
    return loader.loadEmulatorPacks().filter { it.packageName in installed }
}