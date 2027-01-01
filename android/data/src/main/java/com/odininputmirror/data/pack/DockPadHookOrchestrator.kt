package com.odininputmirror.data.pack

import android.content.Context
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.ExtrasKeeper
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.supervisor.DockSessionEnd
import com.odininputmirror.domain.supervisor.DockSessionStart

/**
 * Loads packs and runs [HookRunner]: the hooks when a dock session starts or ends, and the extras on
 * every tick, through [reconcile]. A `mirror.stop` action is forwarded to the supervisor via
 * [Callbacks]; hooks cannot start forwarding, which ModeController owns.
 */
class DockPadHookOrchestrator private constructor(
    private val extras: SystemExtrasRestoreStore,
    private val keeper: ExtrasKeeper?,
    private val loader: PackLoader,
    private val runner: HookRunner,
    private val offeredApps: () -> List<String>,
    private val callbacks: Callbacks,
) {
    internal constructor(
        context: Context,
        shell: MirrorShell,
        extras: SystemExtrasRestoreStore,
        callbacks: Callbacks,
        loader: PackLoader,
        keeper: ExtrasKeeper? = null,
        support: SystemExtraSupport? = null,
    ) : this(
        extras = extras,
        keeper = keeper,
        loader = loader,
        runner =
            runnerFor(shell, extras, callbacks, loader, support) { packageName ->
                context.applicationContext.packageManager
                    .getLaunchIntentForPackage(packageName)
                    ?.component
                    ?.flattenToString()
            },
        offeredApps = {
            autoCloseApps(context.applicationContext.packageManager, context.applicationContext.packageName)
                .map { it.packageName }
        },
        callbacks = callbacks,
    ) {
        reportLoadProblems(callbacks)
    }

    /** Host tests supply the pack loader and the offered apps, without a Context. */
    internal constructor(
        shell: MirrorShell,
        extras: SystemExtrasRestoreStore,
        callbacks: Callbacks,
        loader: PackLoader,
        offered: () -> List<String>,
        keeper: ExtrasKeeper? = null,
        launcherComponent: (String) -> String? = { "$it/.Main" },
    ) : this(
        extras = extras,
        keeper = keeper,
        loader = loader,
        runner = runnerFor(shell, extras, callbacks, loader, null, launcherComponent),
        offeredApps = offered,
        callbacks = callbacks,
    ) {
        reportLoadProblems(callbacks)
    }

    /** Public seam for the supervisor — mirrors HookRunner.Callbacks without exposing it. */
    interface Callbacks {
        fun postNotification(notice: HookAction)

        fun postProblem(problem: PackProblem)

        fun requestMirrorStop()
    }

    /** Something wrong with the packs or the saved values, worded by the app. */
    sealed interface PackProblem {
        data class SavedExtras(
            val problem: BaselineProblem,
        ) : PackProblem

        data object NoPackForModel : PackProblem

        data class PacksNotLoaded(
            val problems: List<PackIssue>,
        ) : PackProblem

        /** An undock left an extra applied: it could not be written back. */
        data object RestoreFailed : PackProblem

        /** An extra turned off while docked is still applied. It is tried again every minute. */
        data object RestoreFailedWhileDocked : PackProblem
    }

    // Worker thread only: when reconcile last tried a restore, so a failing restore is retried on
    // a backoff instead of on every supervisor tick.
    private var lastReconcileAtMs: Long? = null

    // Worker thread only: the last restore outside a dock session left an extra applied.
    private var restoreFailed = false

    // Worker thread only: an undock whose restore has not run yet, and which says so if it fails.
    private var undockRestorePending = false

    private fun reportLoadProblems(callbacks: Callbacks) {
        loadProblems().forEach(callbacks::postProblem)
    }

    private fun loadProblems(): List<PackProblem> {
        val saved = extras.loadProblem()?.let { PackProblem.SavedExtras(it) }
        val device = loader.loadDevicePack()
        val problems = loader.problems()
        val packs =
            when {
                problems.isEmpty() -> null
                // With no other problem, nothing failed to load: no pack is written for this model.
                device == null && problems.all { it is PackIssue.NoDevicePack } -> PackProblem.NoPackForModel
                else -> PackProblem.PacksNotLoaded(problems)
            }
        return listOfNotNull(saved, packs)
    }

    /** Everything wrong now, for the app to show for as long as it lasts. */
    fun currentProblems(): List<PackProblem> {
        val undocked = PackProblem.RestoreFailed.takeIf { restoreFailed && hasPendingRestores() }
        val docked = PackProblem.RestoreFailedWhileDocked.takeIf { runner.hasFailedRestore() }
        return loadProblems() + listOfNotNull(undocked, docked)
    }

    /** True while a dock left extras applied that have not been restored and verified. */
    fun hasPendingRestores(): Boolean = extras.trackedExtraIds().isNotEmpty()

    /** Why saved values could not be loaded, so nothing tracked does not mean nothing is applied. */
    fun baselineProblem(): BaselineProblem? = extras.loadProblem()

    /** Extras whose baselines are still saved, i.e. not yet restored and verified. */
    fun pendingRestoreIds(): Set<String> = extras.trackedExtraIds()

    /**
     * In a dock session, make the handheld match the extras in [settings]. Outside one, restore every
     * extra still applied: after an undock or a turn off, and also after a process death, Force stop,
     * reboot, or update while docked, where no session end ever runs. Retries a failed restore every
     * [RECONCILE_RETRY_MS] while baselines remain. Nothing more is applied once [superseded].
     */
    fun reconcile(
        sessionActive: Boolean,
        settings: MirrorSettings,
        nowMs: Long,
        superseded: () -> Boolean = { false },
    ) {
        extras.retryUnsaved()
        timed {
            if (sessionActive) {
                devicePack()?.let { runner.syncExtras(it, settings, nowMs, superseded) } ?: false
            } else {
                restoreLeftovers(nowMs)
            }
        }
        syncKeeper()
    }

    // Each change takes the privileged service a moment, so a slow dock can be explained by a report.
    private fun timed(change: () -> Boolean) {
        val startedAtMs = extras.clock()
        if (change()) AppLog.i(TAG, "Extras changed in ${extras.clock() - startedAtMs} ms")
    }

    private fun restoreLeftovers(nowMs: Long): Boolean {
        val undocked = undockRestorePending
        undockRestorePending = false
        if (!hasPendingRestores()) return false
        val last = lastReconcileAtMs
        if (last != null && nowMs - last < RECONCILE_RETRY_MS) return false
        lastReconcileAtMs = nowMs
        HookEventLog.record("reconcile — restore leftover extras")
        runner.restoreAllSystemExtras()
        restoreFailed = hasPendingRestores()
        // Turn Off reports its own restore; an undock would otherwise fail with nothing on screen.
        if (undocked && restoreFailed) callbacks.postProblem(PackProblem.RestoreFailed)
        return true
    }

    /** Lists every launcher app, so it is asked only when a dock or an undock will close some. */
    private fun offeredApps(
        closesApps: Boolean,
        settings: MirrorSettings,
    ): List<String> = if (closesApps && settings.hookPackageNames.isNotEmpty()) offeredApps.invoke() else emptyList()

    fun devicePack(): DevicePack? = loader.loadDevicePack()

    /** True while an app Auto-Close took off the screen has not been opened again. */
    fun hasAppToReopen(): Boolean = runner.hasAppToReopen

    fun reopenClosedApp() = runner.reopenClosedApp()

    fun onDockSessionStarted(
        reason: DockSessionStart,
        settings: MirrorSettings,
    ) {
        // What is applied from here on is meant to be.
        restoreFailed = false
        undockRestorePending = false
        val device = devicePack()
        if (device == null) {
            if (hasPendingRestores()) {
                HookEventLog.record("dock session start ($reason) without a device pack")
                runner.restoreAllSystemExtras()
                syncKeeper()
            }
            return
        }
        HookEventLog.record("dock session start ($reason)")
        runner.runDockStart(
            device = device,
            offeredApps = offeredApps(reason == DockSessionStart.Docked, settings),
            enabledHookPackages = settings.hookPackageNames.toSet(),
            realDock = reason == DockSessionStart.Docked,
        )
    }

    /** The next [reconcile] restores the extras, once forwarding has been dealt with. */
    fun onDockSessionEnded(
        reason: DockSessionEnd,
        settings: MirrorSettings,
    ) {
        val device = devicePack()
        if (device == null) {
            HookEventLog.record("dock session end ($reason) without a device pack")
        } else {
            HookEventLog.record("dock session end ($reason)")
            runner.runDockEnd(
                device = device,
                offeredApps = offeredApps(reason == DockSessionEnd.Undocked, settings),
                enabledHookPackages = settings.hookPackageNames.toSet(),
                realUndock = reason == DockSessionEnd.Undocked,
            )
        }
        lastReconcileAtMs = null
        undockRestorePending = reason == DockSessionEnd.Undocked
    }

    /**
     * Restore every applied baseline regardless of current toggles. restoreAll drops only extras
     * that wrote successfully and keeps the rest for a later retry, so a failed write never loses
     * the only copy of a baseline.
     */
    fun restoreAllExtras() {
        HookEventLog.record("restore all extras")
        timed {
            runner.restoreAllSystemExtras()
            true
        }
        syncKeeper()
    }

    // The keeper is started when an extra is applied and stopped once everything is back. When the
    // baselines could not be loaded that is unknown, so a running keeper is left alone.
    private fun syncKeeper() {
        val keeper = keeper ?: return
        if (hasPendingRestores()) {
            keeper.ensureRunning()
        } else if (extras.loadProblem() == null) {
            keeper.stop()
        }
    }

    private companion object {
        const val TAG = "DockPadHooks"
        const val RECONCILE_RETRY_MS = 60_000L

        fun runnerFor(
            shell: MirrorShell,
            extras: SystemExtrasRestoreStore,
            callbacks: Callbacks,
            loader: PackLoader,
            support: SystemExtraSupport?,
            launcherComponent: (String) -> String?,
        ): HookRunner {
            val privileged = PrivilegedHookShell(shell, launcherComponent)
            return HookRunner(
                loader.loadActionCatalog(),
                privileged,
                extras,
                object : HookRunner.Callbacks {
                    override fun postNotification(notice: HookAction) = callbacks.postNotification(notice)

                    override fun requestMirrorStop() = callbacks.requestMirrorStop()
                },
                support ?: SystemExtraSupport(privileged),
            )
        }
    }
}
