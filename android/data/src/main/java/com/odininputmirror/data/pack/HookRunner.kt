package com.odininputmirror.data.pack

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.domain.pack.wantedExtras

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

    // Supervisor thread only. What this process applied in this dock session, by extra; compared with
    // what is wanted instead of the live values, so a change made in Retroid's own settings stays.
    private val applied = mutableMapOf<String, List<HookAction>>()

    // The last change that failed for each extra, so it is tried again on a backoff, not every tick.
    private val failures = mutableMapOf<String, Attempt>()

    private class Attempt(
        val actions: List<HookAction>,
        val atMs: Long,
    )

    /**
     * Start of a dock session. The device's dock hooks and the app closes run only when [realDock]
     * (the display was just docked), never on turning on or resuming. [syncExtras] applies the extras.
     * [offeredApps] are the apps Auto-Close may close; of those, the ones in [enabledHookPackages] are.
     */
    fun runDockStart(
        device: DevicePack,
        offeredApps: List<String>,
        enabledHookPackages: Set<String>,
        realDock: Boolean,
    ) {
        forgetSession()
        allowedPackages = enabledHookPackages
        if (!realDock) return
        runActions(device.dockHooks, device, null)
        restartApps(offeredApps, enabledHookPackages, device)
    }

    /**
     * Make the docked handheld match [settings]: put back each extra no longer wanted, and apply each
     * one that is new or changed. An extra [device] does not have is left until undock.
     */
    fun syncExtras(
        device: DevicePack,
        settings: MirrorSettings,
        nowMs: Long,
    ) {
        val wanted = device.wantedExtras(settings)
        applied.keys.retainAll(wanted.keys)
        val tracked = extras.trackedExtraIds()
        val gone =
            device.systemExtras.filter {
                it.id !in wanted && it.id in tracked && mayTry(it.id, emptyList(), nowMs)
            }
        if (gone.isNotEmpty()) putBack(gone, device, wanted, nowMs)
        for (extra in device.systemExtras) {
            val actions = wanted[extra.id] ?: continue
            if (applied[extra.id] == actions || !mayTry(extra.id, actions, nowMs)) continue
            val outcome =
                runCatching { applyExtra(extra, actions, device) }
                    .onFailure { logFailure("systemExtra dock ${extra.id}", it) }
                    .getOrDefault(ApplyOutcome.Failed)
            if (outcome == ApplyOutcome.Applied) {
                applied[extra.id] = actions
                failures.remove(extra.id)
            } else {
                failures[extra.id] = Attempt(actions, nowMs)
            }
            // The service is not answering, so the others wait for a later tick instead of timing out too.
            if (outcome == ApplyOutcome.NotSaved) break
            if (extra.firmwareRewrites.isNotEmpty() && outcome == ApplyOutcome.Applied) {
                extras.waitForFirmware()
                correctFirmware(extra, device, wanted)
            }
        }
    }

    private fun mayTry(
        extraId: String,
        actions: List<HookAction>,
        nowMs: Long,
    ): Boolean {
        val last = failures[extraId] ?: return true
        return last.actions != actions || nowMs - last.atMs >= RETRY_MS
    }

    private fun putBack(
        gone: List<SystemExtraPack>,
        device: DevicePack,
        wanted: Map<String, List<HookAction>>,
        nowMs: Long,
    ) {
        val ids = gone.map { it.id }.toSet()
        runCatchingLog("systemExtra restore $ids") { extras.restore(privileged, ids) }
        val left = extras.trackedExtraIds()
        gone.forEach { extra ->
            if (extra.id in left) {
                failures[extra.id] = Attempt(emptyList(), nowMs)
                HookEventLog.record("FAIL restore systemExtra ${extra.id}")
            } else {
                failures.remove(extra.id)
                HookEventLog.record("restore systemExtra ${extra.id}")
            }
        }
        // Putting one back can also make the firmware write, and one that stays applied can leave a
        // setting the other had taken over.
        val changed = gone.flatMap { it.changes }.map { it.target }.toSet()
        val staying =
            device.systemExtras.filter { extra ->
                extra.id in applied && extra.firmwareRewrites.any { it.action.target in changed }
            }
        (gone + staying).forEach { correctFirmware(it, device, wanted) }
    }

    /**
     * The firmware has written settings of its own because [cause] changed. Each goes back to what the
     * extra that sets it wants or, with none, to the handheld's own value.
     */
    private fun correctFirmware(
        cause: SystemExtraPack,
        device: DevicePack,
        wanted: Map<String, List<HookAction>>,
    ) {
        for (rewrite in cause.firmwareRewrites) {
            val target = rewrite.action.target
            val owner = wanted.entries.firstOrNull { (_, actions) -> actions.any { it.target == target } }
            if (owner == null) {
                extras.writeOriginal(privileged, cause.id, target, rewrite.unless)
            } else if (owner.key != cause.id && applied[owner.key] == owner.value) {
                extras.exclusive {
                    if (owner.key in extras.trackedExtraIds()) runActions(owner.value, device, null)
                }
            }
        }
    }

    private enum class ApplyOutcome { Applied, Failed, NotSaved }

    // The baseline and the writes it undoes are one step against a restore on another thread: a
    // restore landing between them would drop the baseline before the value changed. Other actions
    // run outside it, since mirror.stop takes the daemon lock that a restoring caller may hold.
    private fun applyExtra(
        extra: SystemExtraPack,
        actions: List<HookAction>,
        device: DevicePack,
    ): ApplyOutcome {
        if (!support.isSupported(extra)) {
            HookEventLog.record("SKIP systemExtra ${extra.id}: ${extra.requiresPresentProp} not on this firmware")
            return ApplyOutcome.Applied
        }
        val (writes, others) = actions.partition { it.type in RESTORED_TYPES }
        val wrote =
            extras.exclusive {
                if (extras.captureUndockBaseline(privileged, extra, device)) {
                    // With nothing saved there is nothing to undo: Do Not Disturb was already on.
                    val run = if (extra.id in extras.trackedExtraIds()) writes else writes.filter { it.type != "dnd" }
                    runActions(run, device, null)
                } else {
                    null
                }
            }
        if (wrote == null) {
            HookEventLog.record("SKIP systemExtra ${extra.id}: current value could not be read or saved")
            return ApplyOutcome.NotSaved
        }
        val ran = runActions(others, device, null)
        return if (wrote && ran) ApplyOutcome.Applied else ApplyOutcome.Failed
    }

    /**
     * End of a dock session. Apps are closed and the device's undock hooks run only when [realUndock]
     * (the display was undocked), never on turning off. The caller restores the extras.
     */
    fun runDockEnd(
        device: DevicePack,
        offeredApps: List<String>,
        enabledHookPackages: Set<String>,
        realUndock: Boolean,
    ) {
        forgetSession()
        allowedPackages = enabledHookPackages
        if (!realUndock) return
        restartApps(offeredApps, enabledHookPackages, device)
        runActions(device.undockHooks, device, null)
    }

    /** Every applied extra goes back, whatever is switched on now. */
    fun restoreAllSystemExtras() {
        runCatchingLog("systemExtra restoreAll") { extras.restoreAll(privileged) }
    }

    private fun forgetSession() {
        applied.clear()
        failures.clear()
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

    /** False when any action could not be carried out; one that is not permitted is only skipped. */
    private fun runActions(
        actions: List<HookAction>,
        device: DevicePack,
        app: String?,
    ): Boolean =
        actions
            .map { action ->
                runCatching { runOne(action, device, app) }
                    .onFailure { logFailure(action.type, it) }
                    .getOrDefault(false)
            }.all { it }

    private fun runOne(
        action: HookAction,
        device: DevicePack,
        app: String?,
    ): Boolean {
        if (action.type !in catalog.allowedTypes) {
            HookEventLog.record("SKIP unknown type ${action.type}")
            return true
        }
        when (action.type) {
            "notify" -> notify(action)
            "mirror.stop" -> {
                callbacks.requestMirrorStop()
                HookEventLog.record("mirror.stop")
            }
            "forceStop" -> return forceStop(action, app)
            "launch" -> return launch(action, app)
            "setprop" -> return setprop(action, device)
            "settings" -> return putSetting(action, device)
            "dnd" -> return delivered("dnd ${action.value}", privileged.setDoNotDisturb(on = true))
            else -> HookEventLog.record("SKIP unimplemented ${action.type}")
        }
        return true
    }

    private fun notify(action: HookAction) {
        val title = action.titleKey ?: action.title ?: return
        callbacks.postNotification(action)
        HookEventLog.record("notify: ${action.textKey ?: title}")
    }

    private fun forceStop(
        action: HookAction,
        app: String?,
    ): Boolean {
        val pkg = resolvePackage(action.packageName, app) ?: return true
        if (!isPackageAllowed(pkg, app)) return notPermitted("forceStop", pkg)
        return delivered("forceStop $pkg", privileged.forceStop(pkg), failure = "forceStop $pkg")
    }

    private fun launch(
        action: HookAction,
        app: String?,
    ): Boolean {
        val pkg = resolvePackage(action.packageName, app) ?: return true
        if (!isPackageAllowed(pkg, app)) return notPermitted("launch", pkg)
        return delivered("launch $pkg", privileged.launch(pkg), failure = "launch $pkg")
    }

    private fun setprop(
        action: HookAction,
        device: DevicePack,
    ): Boolean {
        val key = action.key ?: return true
        val value = action.value ?: return true
        if (key !in device.permittedSetprops) return notPermitted("setprop", key)
        return delivered("setprop $key", privileged.setprop(key, value, device.permittedSetprops))
    }

    private fun putSetting(
        action: HookAction,
        device: DevicePack,
    ): Boolean {
        val ns = action.namespace ?: return true
        val key = action.key ?: return true
        val value = action.value ?: return true
        val permit = SettingsPermit(ns, key)
        if (permit !in device.permittedSettings) return notPermitted("settings", "$ns/$key")
        return delivered("settings $ns/$key", privileged.settingsPut(permit, value, device.permittedSettings))
    }

    private fun notPermitted(
        type: String,
        what: String,
    ): Boolean {
        HookEventLog.record("SKIP $type not permitted: $what")
        return true
    }

    private fun delivered(
        what: String,
        ok: Boolean,
        failure: String = "$what not delivered",
    ): Boolean {
        HookEventLog.record(if (ok) what else "FAIL $failure")
        return ok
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
        const val RETRY_MS = 60_000L

        // Undone from the baseline saved before them.
        val RESTORED_TYPES = setOf("setprop", "settings", "dnd")
        val CLOSE = HookAction("forceStop", packageName = "@package")
        val OPEN = HookAction("launch", packageName = "@package")
    }
}

private fun runCatchingLog(
    label: String,
    block: () -> Unit,
) {
    runCatching(block).onFailure { logFailure(label, it) }
}

private fun logFailure(
    label: String,
    failure: Throwable,
) {
    val msg = "FAIL $label: ${failure.message}"
    HookEventLog.record(msg)
    AppLog.w("HookRunner", msg, failure)
}
