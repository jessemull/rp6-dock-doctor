package com.odininputmirror.data.pack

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
    private val callbacks: Callbacks,
) {
    private var allowedPackages: Set<String> = emptySet()
    interface Callbacks {
        fun postNotification(title: String, text: String)
        fun requestMirrorStart()
        fun requestMirrorStop()
    }

    fun runDockTransition(
        device: DevicePack,
        emulators: List<EmulatorPack>,
        enabledHookPackages: Set<String>,
        enabledSystemExtraIds: Set<String>,
        systemExtrasMaster: Boolean,
    ) {
        allowedPackages = enabledHookPackages
        runActions(device.dockHooks, device, null)
        if (systemExtrasMaster) {
            device.systemExtras
                .filter { it.id in enabledSystemExtraIds }
                .forEach { extra ->
                    runCatchingLog("systemExtra dock ${extra.id}") {
                        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra)
                        runActions(extra.dockActions, device, null)
                    }
                }
        }
        emulators
            .filter { it.packageName in enabledHookPackages && it.restartOnDock }
            .forEach { pack ->
                runActions(pack.dockHooks, device, pack)
            }
    }

    fun runUndockTransition(
        device: DevicePack,
        emulators: List<EmulatorPack>,
        enabledHookPackages: Set<String>,
        enabledSystemExtraIds: Set<String>,
        systemExtrasMaster: Boolean,
    ) {
        allowedPackages = enabledHookPackages
        emulators
            .filter { it.packageName in enabledHookPackages && it.restartOnUndock }
            .forEach { pack ->
                runActions(pack.undockHooks, device, pack)
            }
        if (systemExtrasMaster) {
            device.systemExtras
                .filter { it.id in enabledSystemExtraIds }
                .forEach { extra ->
                    runCatchingLog("systemExtra undock ${extra.id}") {
                        SystemExtrasRestoreStore.restore(privileged, extra)
                        runActions(extra.undockActions, device, null)
                    }
                }
        }
        runActions(device.undockHooks, device, null)
    }

    fun restoreAllSystemExtras(device: DevicePack, enabledSystemExtraIds: Set<String>) {
        device.systemExtras
            .filter { it.id in enabledSystemExtraIds }
            .forEach { extra ->
                SystemExtrasRestoreStore.restore(privileged, extra)
            }
    }

    private fun runActions(actions: List<HookAction>, device: DevicePack, emulator: EmulatorPack?) {
        for (action in actions) {
            runCatching {
                runOne(action, device, emulator)
            }.onFailure { failure ->
                HookEventLog.record("FAIL ${action.type}: ${failure.message}")
            }
        }
    }

    private fun runOne(action: HookAction, device: DevicePack, emulator: EmulatorPack?) {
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
            "mirror.start" -> {
                callbacks.requestMirrorStart()
                HookEventLog.record("mirror.start")
            }
            "mirror.stop" -> {
                callbacks.requestMirrorStop()
                HookEventLog.record("mirror.stop")
            }
            "forceStop" -> {
                val pkg = resolvePackage(action.packageName, emulator) ?: return
                if (!isPackageAllowed(pkg, emulator)) return
                privileged.forceStop(pkg)
                HookEventLog.record("forceStop $pkg")
            }
            "launch" -> {
                val pkg = resolvePackage(action.packageName, emulator) ?: return
                if (!isPackageAllowed(pkg, emulator)) return
                privileged.launch(pkg)
                HookEventLog.record("launch $pkg")
            }
            "setprop" -> {
                val key = action.key ?: return
                val value = action.value ?: return
                if (key !in device.permittedSetprops) {
                    HookEventLog.record("SKIP setprop not permitted: $key")
                    return
                }
                privileged.setprop(key, value)
                HookEventLog.record("setprop $key")
            }
            "settings" -> {
                val ns = action.namespace ?: return
                val key = action.key ?: return
                val value = action.value ?: return
                val permit = SettingsPermit(ns, key)
                if (permit !in device.permittedSettings) {
                    HookEventLog.record("SKIP settings not permitted: $ns/$key")
                    return
                }
                privileged.settingsPut(permit, value)
                HookEventLog.record("settings $ns/$key")
            }
            else -> HookEventLog.record("SKIP unimplemented ${action.type}")
        }
    }

    private fun resolvePackage(raw: String?, emulator: EmulatorPack?): String? {
        if (raw == null) return null
        if (raw == "@package" || raw == "@self") return emulator?.packageName
        return raw
    }

    private fun isPackageAllowed(pkg: String, emulator: EmulatorPack?): Boolean =
        emulator != null || pkg in allowedPackages
}

private fun runCatchingLog(label: String, block: () -> Unit) {
    runCatching(block).onFailure {
        HookEventLog.record("FAIL $label: ${it.message}")
    }
}