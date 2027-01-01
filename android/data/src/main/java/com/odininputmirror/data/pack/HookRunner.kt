package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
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
            val wanted = device.systemExtras.filter { it.id in enabledSystemExtraIds }
            val (supported, missing) = wanted.partition(support::isSupported)
            missing.forEach {
                HookEventLog.record("SKIP systemExtra ${it.id}: ${it.requiresPresentProp} not on this firmware")
            }
            if (supported.isNotEmpty()) runCatchingLog("systemExtra dock") { applyExtras(supported, device) }
        }
        if (realDock) restartApps(offeredApps, enabledHookPackages, device)
    }

    // All the reads, then one save, then all the writes. The baseline and the writes it undoes are one step against a restore on another thread: a
    // restore landing between them would drop the baseline before the value changed. Other actions
    // run outside it, since mirror.stop takes the daemon lock that a restoring caller may hold.
    private fun applyExtras(
        wanted: List<SystemExtraPack>,
        device: DevicePack,
    ) {
        val saved =
            extras.exclusive {
                extras.captureUndockBaselines(privileged, wanted, device).also { saved ->
                    val actions = wanted.filter { it.id in saved }.flatMap { it.dockActions }
                    runCatchingLog("systemExtra dock writes") { write(actions.filter(::isWrite), device) }
                }
            }
        wanted.forEach { extra ->
            if (extra.id in saved) {
                runActions(extra.dockActions.filterNot(::isWrite), device, null)
            } else {
                HookEventLog.record("SKIP systemExtra ${extra.id}: current value could not be read or saved")
            }
        }
    }

    private fun isWrite(action: HookAction) = action.type == "setprop" || action.type == "settings"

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
            "setprop", "settings" -> write(listOf(action), device)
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

    // One command for all of them, since each costs a wait on the service.
    private fun write(
        actions: List<HookAction>,
        device: DevicePack,
    ) {
        val permitted = device.permittedKeys()
        val writes = actions.mapNotNull { permittedWrite(it, permitted) }
        if (writes.isEmpty()) return
        val delivered = privileged.write(writes, permitted)
        writes.forEach {
            val name = "${typeOf(it.target)} ${nameOf(it.target)}"
            HookEventLog.record(if (delivered) name else "FAIL $name not delivered")
        }
    }

    private fun permittedWrite(
        action: HookAction,
        permitted: Set<DeviceKey>,
    ): DeviceWrite? {
        if (action.type !in catalog.allowedTypes) {
            HookEventLog.record("SKIP unknown type ${action.type}")
            return null
        }
        val key = action.deviceKey() ?: return null
        val value = action.value ?: return null
        if (key !in permitted) {
            HookEventLog.record("SKIP ${typeOf(key)} not permitted: ${nameOf(key)}")
            return null
        }
        return when (key) {
            is DeviceKey.Prop -> DeviceWrite.Setprop(key.name, value)
            is DeviceKey.Setting -> DeviceWrite.Settings(key.permit, value)
        }
    }

    private fun typeOf(key: DeviceKey) = if (key is DeviceKey.Prop) "setprop" else "settings"

    private fun nameOf(key: DeviceKey) =
        when (key) {
            is DeviceKey.Prop -> key.name
            is DeviceKey.Setting -> "${key.permit.namespace}/${key.permit.key}"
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
