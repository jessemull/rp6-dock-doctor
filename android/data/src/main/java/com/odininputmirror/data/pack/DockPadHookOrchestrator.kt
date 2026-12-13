package com.odininputmirror.data.pack

import android.content.Context
import android.content.pm.PackageManager
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.pack.DevicePack

/**
 * Loads packs and runs [HookRunner] on TvPad enter/exit. Mirror start/stop actions are forwarded to
 * the supervisor via [Callbacks] (hooks must not bypass ModeController).
 */
class DockPadHookOrchestrator(
    context: Context,
    shell: MirrorShell,
    private val callbacks: Callbacks,
) {
    /** Public seam for the supervisor — mirrors HookRunner.Callbacks without exposing it. */
    interface Callbacks {
        fun postNotification(title: String, text: String)
        fun requestMirrorStart()
        fun requestMirrorStop()
    }

    private val loader = PackLoader(context)
    private val catalog = loader.loadActionCatalog()
    private val privileged = PrivilegedHookShell(shell)
    private val runner = HookRunner(
        catalog,
        privileged,
        object : HookRunner.Callbacks {
            override fun postNotification(title: String, text: String) =
                callbacks.postNotification(title, text)
            override fun requestMirrorStart() = callbacks.requestMirrorStart()
            override fun requestMirrorStop() = callbacks.requestMirrorStop()
        },
    )
    private val packageManager = context.applicationContext.packageManager

    fun devicePack(): DevicePack? = loader.loadDevicePack()

    fun installedEmulators() = installedEmulatorPacks(packageManager, loader)

    fun onPadModeChanged(previous: PadMode?, current: PadMode, settings: MirrorSettings) {
        val device = devicePack() ?: return
        val emulators = installedEmulators()
        val hookPackages = settings.hookPackageNames.toSet()
        val extraIds = settings.enabledSystemExtraIds.toSet()
        when {
            previous != PadMode.TvPad && current == PadMode.TvPad -> {
                HookEventLog.record("transition → TvPad")
                runner.runDockTransition(
                    device = device,
                    emulators = emulators,
                    enabledHookPackages = hookPackages,
                    enabledSystemExtraIds = extraIds,
                    systemExtrasMaster = settings.systemExtrasEnabled,
                )
            }
            previous == PadMode.TvPad && current != PadMode.TvPad -> {
                HookEventLog.record("transition ← TvPad")
                runner.runUndockTransition(
                    device = device,
                    emulators = emulators,
                    enabledHookPackages = hookPackages,
                    enabledSystemExtraIds = extraIds,
                    systemExtrasMaster = settings.systemExtrasEnabled,
                )
            }
        }
    }

    fun onMasterDisabled(settings: MirrorSettings) {
        val device = devicePack() ?: return
        HookEventLog.record("master off — restore")
        runner.restoreAllSystemExtras(device, settings.enabledSystemExtraIds.toSet())
        SystemExtrasRestoreStore.clearAll()
    }
}