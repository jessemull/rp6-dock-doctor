package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SettingsPermit

/**
 * Executes only typed actions from packs. Free-form shell from JSON is never passed to PServer.
 */
internal class HookRunner(
    private val catalog: HookActionCatalog,
    private val privileged: PrivilegedHookShell,
    private val extras: SystemExtrasRestoreStore,
    private val callbacks: Callbacks,
    private val support: SystemExtraSupport = SystemExtraSupport(privileged),
) {
    private var allowedPackages: Set<String> = emptySet()

    interface Callbacks {
        fun postNotification(
            title: String,
            text: String,
        )

        fun requestMirrorStop()
    }

    /**
     * Start of a dock session. Extras apply on every start; the device's dock hooks and the emulator
     * closes run only when [realDock] (the display was just docked), never on turning on or resuming.
     */
    fun runDockStart(
        device: DevicePack,
        emulators: List<EmulatorPack>,
        enabledHookPackages: Set<String>,
        enabledSystemExtraIds: Set<String>,
        systemExtrasMaster: Boolean,
        realDock: Boolean,
        relaunchPackages: Set<String> = emptySet(),
    ) {
        allowedPackages = enabledHookPackages
        if (realDock) runActions(device.dockHooks, device, null)
        if (systemExtrasMaster) {
            device.systemExtras
                .filter { it.id in enabledSystemExtraIds }
                .forEach { extra ->
                    if (!support.isSupported(extra)) {
                        HookEventLog.record(
                            "SKIP systemExtra ${extra.id}: ${extra.requiresPresentProp} not on this firmware",
                        )
                        return@forEach
                    }
                    runCatchingLog("systemExtra dock ${extra.id}") {
                        if (extras.captureUndockBaseline(privileged, extra, device)) {
                            runActions(extra.dockActions, device, null)
                        } else {
                            HookEventLog.record("SKIP systemExtra ${extra.id}: baseline not saved")
                        }
                    }
                }
        }
        if (!realDock) return
        emulators
            .filter { it.packageName in enabledHookPackages && it.restartOnDock }
            .forEach { pack ->
                runActions(pack.dockHooks, device, pack)
                relaunchIfChosen(pack, device, relaunchPackages)
            }
    }

    /**
     * End of a dock session. Every applied extra goes back; emulators are closed and the device's
     * undock hooks run only when [realUndock] (the display was undocked), never on turning off.
     */
    fun runDockEnd(
        device: DevicePack,
        emulators: List<EmulatorPack>,
        enabledHookPackages: Set<String>,
        realUndock: Boolean,
        relaunchPackages: Set<String> = emptySet(),
    ) {
        allowedPackages = enabledHookPackages
        if (realUndock) {
            emulators
                .filter { it.packageName in enabledHookPackages && it.restartOnUndock }
                .forEach { pack ->
                    runActions(pack.undockHooks, device, pack)
                    relaunchIfChosen(pack, device, relaunchPackages)
                }
        }
        // Restore every applied extra regardless of current toggles (toggles only gate dock apply).
        // Do not re-run fixed undockActions — those pack values would overwrite the baseline.
        runCatchingLog("systemExtra undock restoreAll") {
            extras.restoreAll(privileged, device)
        }
        if (realUndock) runActions(device.undockHooks, device, null)
    }

    fun restoreAllSystemExtras(device: DevicePack) {
        extras.restoreAll(privileged, device)
    }

    private fun relaunchIfChosen(
        pack: EmulatorPack,
        device: DevicePack,
        relaunchPackages: Set<String>,
    ) {
        if (pack.packageName !in relaunchPackages) return
        runActions(listOf(HookAction("launch", packageName = "@package")), device, pack)
    }

    private fun runActions(
        actions: List<HookAction>,
        device: DevicePack,
        emulator: EmulatorPack?,
    ) {
        for (action in actions) {
            runCatching {
                runOne(action, device, emulator)
            }.onFailure { failure ->
                val msg = "FAIL ${action.type}: ${failure.message}"
                HookEventLog.record(msg)
                AppLog.w(TAG, msg, failure)
            }
        }
    }

    private fun runOne(
        action: HookAction,
        device: DevicePack,
        emulator: EmulatorPack?,
    ) {
        if (action.type !in catalog.allowedTypes) {
            HookEventLog.record("SKIP unknown type ${action.type}")
            return
        }
        when (action.type) {
            "notify" -> {
                val title = action.title ?: return
                val text = action.text ?: ""
                callbacks.postNotification(title, text)
                HookEventLog.record("notify: $title")
            }
            "mirror.stop" -> {
                callbacks.requestMirrorStop()
                HookEventLog.record("mirror.stop")
            }
            "forceStop" -> {
                val pkg = resolvePackage(action.packageName, emulator) ?: return
                if (!isPackageAllowed(pkg, emulator)) return
                if (privileged.forceStop(pkg)) {
                    HookEventLog.record("forceStop $pkg")
                } else {
                    HookEventLog.record("FAIL forceStop $pkg")
                }
            }
            "launch" -> {
                val pkg = resolvePackage(action.packageName, emulator) ?: return
                if (!isPackageAllowed(pkg, emulator)) return
                if (privileged.launch(pkg)) {
                    HookEventLog.record("launch $pkg")
                } else {
                    HookEventLog.record("FAIL launch $pkg")
                }
            }
            "setprop" -> {
                val key = action.key ?: return
                val value = action.value ?: return
                if (!privileged.setprop(key, value, device.permittedSetprops)) {
                    HookEventLog.record("SKIP setprop not permitted: $key")
                    return
                }
                HookEventLog.record("setprop $key")
            }
            "settings" -> {
                val ns = action.namespace ?: return
                val key = action.key ?: return
                val value = action.value ?: return
                val permit = SettingsPermit(ns, key)
                if (!privileged.settingsPut(permit, value, device.permittedSettings)) {
                    HookEventLog.record("SKIP settings not permitted: $ns/$key")
                    return
                }
                HookEventLog.record("settings $ns/$key")
            }
            else -> HookEventLog.record("SKIP unimplemented ${action.type}")
        }
    }

    private fun resolvePackage(
        raw: String?,
        emulator: EmulatorPack?,
    ): String? {
        if (raw == null) return null
        if (raw == "@package" || raw == "@self") return emulator?.packageName
        return raw
    }

    private fun isPackageAllowed(
        pkg: String,
        emulator: EmulatorPack?,
    ): Boolean =
        when {
            emulator != null -> pkg == emulator.packageName
            else -> pkg in allowedPackages
        }

    private companion object {
        const val TAG = "HookRunner"
    }
}

private fun runCatchingLog(
    label: String,
    block: () -> Unit,
) {
    runCatching(block).onFailure {
        val msg = "FAIL $label: ${it.message}"
        HookEventLog.record(msg)
        AppLog.w("HookRunner", msg, it)
    }
}
