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
    ) {
        /** Whether it is too soon to try [next] after this failed. */
        fun blocks(
            next: List<HookAction>,
            nowMs: Long,
        ) = actions == next && nowMs - atMs < RETRY_MS
    }

    // Extras whose change the firmware answered, when writing over that answer failed, and when it did.
    private val uncorrected = mutableMapOf<String, Long>()

    // How much of what charging changed has been written over.
    private var answeredCharging = 0

    /** One pass of [syncExtras]. */
    private class Sync(
        val device: DevicePack,
        settings: MirrorSettings,
        val nowMs: Long,
        val superseded: () -> Boolean,
    ) {
        val wanted = device.wantedExtras(settings)
        val choices = settings.systemExtraChoices

        /** The extra that is set to write [target], or null. */
        fun ownerOf(target: String): String? =
            wanted.entries.firstOrNull { (_, actions) -> actions.any { it.target == target } }?.key

        fun chosenOption(extra: SystemExtraPack) = extra.options.firstOrNull { it.id == choices[extra.id] }
    }

    /** True while an extra turned off during this dock is still applied, because putting it back failed. */
    fun hasFailedRestore(): Boolean {
        val tracked = extras.trackedExtraIds()
        return failures.any { (id, failure) -> failure.actions.isEmpty() && id in tracked }
    }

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
     * one that is new or changed. An extra [device] does not have is left until undock. Stops once
     * [superseded]. Returns whether anything was tried.
     */
    fun syncExtras(
        device: DevicePack,
        settings: MirrorSettings,
        nowMs: Long,
        superseded: () -> Boolean = { false },
    ): Boolean {
        val sync = Sync(device, settings, nowMs, superseded)
        applied.keys.retainAll(sync.wanted.keys)
        val tracked = extras.trackedExtraIds()
        val gone =
            device.systemExtras.filter {
                it.id !in sync.wanted && it.id in tracked && failures[it.id]?.blocks(emptyList(), nowMs) != true
            }
        if (gone.isNotEmpty()) putBack(gone, sync)
        val tried = applyDue(sync)
        val overdue = device.systemExtras.filter { nowMs - (uncorrected[it.id] ?: nowMs) >= RETRY_MS }
        overdue.forEach { correctFirmware(it, sync) }
        val recharged = answerCharging(sync)
        return gone.isNotEmpty() || tried || overdue.isNotEmpty() || recharged
    }

    private fun applyDue(sync: Sync): Boolean {
        val rewritten =
            sync.device.systemExtras
                .flatMap { it.firmwareRewrites }
                .map { it.action.target }
                .toSet()
        // An extra that sets what the firmware rewrites goes after the wait for it, and the others during it.
        val (after, during) =
            sync.device.systemExtras.partition { extra ->
                extra.firmwareRewrites.isEmpty() && extra.changes.any { it.target in rewritten }
            }
        val answered = mutableMapOf<SystemExtraPack, Long>()

        fun settle() {
            answered.values.maxOrNull()?.let { extras.waitForFirmware(it) }
            answered.keys.forEach { correctFirmware(it, sync) }
            answered.clear()
        }
        var tried = false
        for (extra in during + after) {
            if (extra in after) settle()
            if (!isDue(extra, sync)) continue
            val outcome = tryToApply(extra, sync)
            if (outcome == ApplyOutcome.Superseded) return true
            tried = true
            // The service is not answering, so the others wait for a later tick instead of timing out too.
            if (outcome == ApplyOutcome.NotSaved) break
            // Also when only some of it was written: that can be the part the firmware answers.
            if (extra.firmwareRewrites.isNotEmpty()) answered[extra] = extras.clock()
        }
        settle()
        return tried
    }

    private fun isDue(
        extra: SystemExtraPack,
        sync: Sync,
    ): Boolean {
        val actions = sync.wanted[extra.id] ?: return false
        val needed = sync.chosenOption(extra)?.requires?.extraId
        // The fan is only safe to turn off once the handheld really is in the mode that allows it.
        val ready = needed == null || (needed in applied && applied[needed] == sync.wanted[needed])
        return ready && applied[extra.id] != actions && failures[extra.id]?.blocks(actions, sync.nowMs) != true
    }

    private fun tryToApply(
        extra: SystemExtraPack,
        sync: Sync,
    ): ApplyOutcome {
        val actions = sync.wanted.getValue(extra.id)
        val outcome =
            runCatching { applyExtra(extra, actions, sync) }
                .onFailure { logFailure("systemExtra dock ${extra.id}", it) }
                .getOrDefault(ApplyOutcome.Failed)
        when (outcome) {
            ApplyOutcome.Applied -> {
                applied[extra.id] = actions
                failures.remove(extra.id)
            }
            ApplyOutcome.Failed, ApplyOutcome.NotSaved -> {
                // Part of it may be written, so the earlier choice no longer counts as applied either.
                applied.remove(extra.id)
                failures[extra.id] = Attempt(actions, sync.nowMs)
            }
            ApplyOutcome.Superseded -> Unit
        }
        return outcome
    }

    private fun putBack(
        gone: List<SystemExtraPack>,
        sync: Sync,
    ) {
        val ids = gone.map { it.id }.toSet()
        runCatchingLog("systemExtra restore $ids") { extras.restore(privileged, ids) }
        val left = extras.trackedExtraIds()
        gone.forEach { extra ->
            if (extra.id in left) {
                failures[extra.id] = Attempt(emptyList(), sync.nowMs)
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
            sync.device.systemExtras.filter { extra ->
                extra.id in left && extra.firmwareRewrites.any { it.action.target in changed }
            }
        (gone + staying).distinct().forEach { correctFirmware(it, sync) }
    }

    /**
     * The firmware has written settings of its own because [cause] changed. Each goes back to what the
     * extra that sets it wants or, with none, to the handheld's own value. One that fails is tried again
     * by a later [syncExtras].
     */
    private fun correctFirmware(
        cause: SystemExtraPack,
        sync: Sync,
    ) {
        // Null unless it really is set: an option's exceptions do not hold for one that failed.
        val option = sync.choices[cause.id]?.takeIf { cause.id in applied }
        val corrected =
            cause.firmwareRewrites.map { rewrite ->
                val target = rewrite.action.target
                when (val owner = sync.ownerOf(target)) {
                    null -> extras.writeOriginal(privileged, cause.id, target) { rewrite.whileDocked(it, option) }
                    cause.id -> true
                    else -> writeAgain(owner, sync)
                }
            }
        if (corrected.all { it }) uncorrected.remove(cause.id) else uncorrected[cause.id] = sync.nowMs
    }

    // False when that failed. An extra that is not applied yet writes its own values when it is.
    private fun writeAgain(
        extraId: String,
        sync: Sync,
    ): Boolean {
        val actions = sync.wanted.getValue(extraId)
        if (applied[extraId] != actions) return true
        return extras.exclusive {
            val writes = actions.filter { it.type in RESTORED_TYPES }
            extraId !in extras.trackedExtraIds() || runActions(writes, sync.device, null)
        }
    }

    // Charging can start again while docked. An extra that sets what the firmware then changed writes it
    // again; with none the handheld does what it does undocked.
    private fun answerCharging(sync: Sync): Boolean {
        val seen = extras.charging.rewriteCount
        if (seen == answeredCharging || failures[CHARGING]?.blocks(emptyList(), sync.nowMs) == true) return false
        val owners =
            sync.device.chargingRewrites
                .mapNotNull { sync.ownerOf(it.target) }
                .distinct()
        if (owners.all { writeAgain(it, sync) }) {
            answeredCharging = seen
            failures.remove(CHARGING)
        } else {
            failures[CHARGING] = Attempt(emptyList(), sync.nowMs)
        }
        return owners.isNotEmpty()
    }

    private enum class ApplyOutcome { Applied, Failed, NotSaved, Superseded }

    // The baseline and the writes it undoes are one step against a restore on another thread: a
    // restore landing between them would drop the baseline before the value changed. Other actions
    // run outside it, since mirror.stop takes the daemon lock that a restoring caller may hold.
    private fun applyExtra(
        extra: SystemExtraPack,
        actions: List<HookAction>,
        sync: Sync,
    ): ApplyOutcome {
        val device = sync.device
        if (!support.isSupported(extra)) {
            HookEventLog.record("SKIP systemExtra ${extra.id}: ${extra.requiresPresentProp} not on this firmware")
            return ApplyOutcome.Applied
        }
        val (writes, others) = actions.partition { it.type in RESTORED_TYPES }
        val outcome =
            extras.exclusive {
                when {
                    // Looked at again in here: a Turn Off marks itself before it waits to restore.
                    sync.superseded() -> ApplyOutcome.Superseded
                    !extras.captureUndockBaseline(privileged, extra, device) -> ApplyOutcome.NotSaved
                    else -> {
                        // With nothing saved there is nothing to undo: Do Not Disturb was already on.
                        val saved = extra.id in extras.trackedExtraIds()
                        val run = if (saved) writes else writes.filter { it.type != "dnd" }
                        if (runActions(run, device, null)) ApplyOutcome.Applied else ApplyOutcome.Failed
                    }
                }
            }
        if (outcome == ApplyOutcome.NotSaved) {
            HookEventLog.record("SKIP systemExtra ${extra.id}: current value could not be read or saved")
        }
        if (outcome == ApplyOutcome.NotSaved || outcome == ApplyOutcome.Superseded) return outcome
        return if (runActions(others, device, null)) outcome else ApplyOutcome.Failed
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
        uncorrected.clear()
        answeredCharging = extras.charging.rewriteCount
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
        // Stands in for an extra's id in [failures].
        const val CHARGING = "charging"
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

private fun notPermitted(
    type: String,
    what: String,
): Boolean {
    HookEventLog.record("SKIP $type not permitted: $what")
    return true
}
