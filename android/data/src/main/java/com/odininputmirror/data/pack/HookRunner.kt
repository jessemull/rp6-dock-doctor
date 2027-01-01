package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack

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

    // The app that was on screen when it was closed, until [reopenClosedApp] opens it again.
    private var closedOnScreen: Pair<String, DevicePack>? = null

    val hasAppToReopen: Boolean get() = closedOnScreen != null

    /** Open the app the last close took off the screen; called once forwarding has caught up. */
    fun reopenClosedApp() {
        val (app, device) = closedOnScreen ?: return
        closedOnScreen = null
        runActions(listOf(OPEN), device, app)
    }

    interface Callbacks {
        /** A `notify` hook; the app words and posts it. */
        fun postNotification(notice: HookAction)

        fun requestMirrorStop()
    }

    /**
     * Start of a dock session. Extras apply on every start; the device's dock hooks and the app
     * closes run only when [realDock] (the display was just docked), never on turning on or resuming.
     * [offeredApps] are the apps Auto-Close may close; of those, the ones in [enabledHookPackages] are.
     */
    fun runDockStart(
        device: DevicePack,
        offeredApps: List<String>,
        enabledHookPackages: Set<String>,
        enabledSystemExtraIds: Set<String>,
        systemExtrasMaster: Boolean,
        realDock: Boolean,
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
                    runCatchingLog("systemExtra dock ${extra.id}") { applyExtra(extra, device) }
                }
        }
        if (realDock) restartApps(offeredApps, enabledHookPackages, device)
    }

    // The baseline and the writes it undoes are one step against a restore on another thread: a
    // restore landing between them would drop the baseline before the value changed. Other actions
    // run outside it, since mirror.stop takes the daemon lock that a restoring caller may hold.
    private fun applyExtra(
        extra: SystemExtraPack,
        device: DevicePack,
    ) {
        val (writes, others) = extra.dockActions.partition { it.type == "setprop" || it.type == "settings" }
        val saved =
            extras.exclusive {
                extras.captureUndockBaseline(privileged, extra, device).also {
                    if (it) runActions(writes, device, null)
                }
            }
        if (saved) {
            runActions(others, device, null)
        } else {
            HookEventLog.record("SKIP systemExtra ${extra.id}: current value could not be read or saved")
        }
    }

    /**
     * End of a dock session. Every applied extra goes back; apps are closed and the device's
     * undock hooks run only when [realUndock] (the display was undocked), never on turning off.
     */
    fun runDockEnd(
        device: DevicePack,
        offeredApps: List<String>,
        enabledHookPackages: Set<String>,
        realUndock: Boolean,
    ) {
        allowedPackages = enabledHookPackages
        if (realUndock) restartApps(offeredApps, enabledHookPackages, device)
        // Restore every applied extra regardless of current toggles (toggles only gate dock apply).
        // Do not re-run fixed undockActions — those pack values would overwrite the baseline.
        runCatchingLog("systemExtra undock restoreAll") {
            extras.restoreAll(privileged)
        }
        if (realUndock) runActions(device.undockHooks, device, null)
    }

    fun restoreAllSystemExtras() {
        extras.restoreAll(privileged)
    }

    // Closes each chosen app. The one on screen is kept for [reopenClosedApp], so docking or
    // undocking mid-game lands back in it; an app in the background stays closed and is not pushed
    // in front. One still waiting from the edge before stays waiting.
    private fun restartApps(
        offeredApps: List<String>,
        enabledHookPackages: Set<String>,
        device: DevicePack,
    ) {
        val chosen = offeredApps.filter { it in enabledHookPackages }
        if (chosen.isEmpty()) return
        val onScreen = privileged.foregroundPackage()
        chosen.forEach { app ->
            runActions(listOf(CLOSE), device, app)
            if (app == onScreen) closedOnScreen = app to device
        }
    }

    private fun runActions(
        actions: List<HookAction>,
        device: DevicePack,
        app: String?,
    ) {
        for (action in actions) {
            runCatching {
                runOne(action, device, app)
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
        app: String?,
    ) {
        if (action.type !in catalog.allowedTypes) {
            HookEventLog.record("SKIP unknown type ${action.type}")
            return
        }
        when (action.type) {
            "notify" -> notify(action)
            "mirror.stop" -> {
                callbacks.requestMirrorStop()
                HookEventLog.record("mirror.stop")
            }
            "forceStop" -> forceStop(action, app)
            "launch" -> launch(action, app)
            "setprop" -> setprop(action, device)
            "settings" -> putSetting(action, device)
            else -> HookEventLog.record("SKIP unimplemented ${action.type}")
        }
    }

    private fun notify(action: HookAction) {
        val title = action.titleKey ?: action.title ?: return
        callbacks.postNotification(action)
        HookEventLog.record("notify: ${action.textKey ?: title}")
    }

    private fun forceStop(
        action: HookAction,
        app: String?,
    ) {
        val pkg = resolvePackage(action.packageName, app) ?: return
        when {
            !isPackageAllowed(pkg, app) -> HookEventLog.record("SKIP forceStop not permitted: $pkg")
            privileged.forceStop(pkg) -> HookEventLog.record("forceStop $pkg")
            else -> HookEventLog.record("FAIL forceStop $pkg")
        }
    }

    private fun launch(
        action: HookAction,
        app: String?,
    ) {
        val pkg = resolvePackage(action.packageName, app) ?: return
        when {
            !isPackageAllowed(pkg, app) -> HookEventLog.record("SKIP launch not permitted: $pkg")
            privileged.launch(pkg) -> HookEventLog.record("launch $pkg")
            else -> HookEventLog.record("FAIL launch $pkg")
        }
    }

    private fun setprop(
        action: HookAction,
        device: DevicePack,
    ) {
        val key = action.key ?: return
        val value = action.value ?: return
        when {
            key !in device.permittedSetprops -> HookEventLog.record("SKIP setprop not permitted: $key")
            privileged.setprop(key, value, device.permittedSetprops) -> HookEventLog.record("setprop $key")
            else -> HookEventLog.record("FAIL setprop $key not delivered")
        }
    }

    private fun putSetting(
        action: HookAction,
        device: DevicePack,
    ) {
        val ns = action.namespace ?: return
        val key = action.key ?: return
        val value = action.value ?: return
        val permit = SettingsPermit(ns, key)
        when {
            permit !in device.permittedSettings ->
                HookEventLog.record("SKIP settings not permitted: $ns/$key")
            privileged.settingsPut(permit, value, device.permittedSettings) ->
                HookEventLog.record("settings $ns/$key")
            else -> HookEventLog.record("FAIL settings $ns/$key not delivered")
        }
    }

    private fun resolvePackage(
        raw: String?,
        app: String?,
    ): String? {
        if (raw == null) return null
        if (raw == "@package") return app
        return raw
    }

    private fun isPackageAllowed(
        pkg: String,
        app: String?,
    ): Boolean =
        when {
            app != null -> pkg == app
            else -> pkg in allowedPackages
        }

    private companion object {
        const val TAG = "HookRunner"
        val CLOSE = HookAction("forceStop", packageName = "@package")
        val OPEN = HookAction("launch", packageName = "@package")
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
