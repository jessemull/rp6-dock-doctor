package com.odininputmirror.data.pack

import android.content.Context
import com.odininputmirror.data.ExtrasKeeper
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.supervisor.DockSessionEnd
import com.odininputmirror.domain.supervisor.DockSessionStart

/**
 * Loads packs and runs [HookRunner] when a dock session starts or ends. A `mirror.stop` action is forwarded to the
 * supervisor via [Callbacks]; hooks cannot start forwarding, which ModeController owns.
 */
class DockPadHookOrchestrator private constructor(
    private val extras: SystemExtrasRestoreStore,
    private val keeper: ExtrasKeeper?,
    private val loader: PackLoader,
    private val runner: HookRunner,
    private val offeredApps: () -> List<String>,
) {
    internal constructor(
        context: Context,
        shell: MirrorShell,
        extras: SystemExtrasRestoreStore,
        callbacks: Callbacks,
        keeper: ExtrasKeeper? = null,
        support: SystemExtraSupport? = null,
    ) : this(
        extras = extras,
        keeper = keeper,
        loader = PackLoader(context),
        runner = runnerFor(shell, extras, callbacks, PackLoader(context), support),
        offeredApps = {
            autoCloseApps(context.applicationContext.packageManager, context.applicationContext.packageName)
                .map { it.packageName }
        },
    ) {
        reportLoadProblems(callbacks)
    }

    /** Host tests supply the pack loader and the offered apps, without a Context. */
    internal constructor(
        shell: MirrorShell,
        extras: SystemExtrasRestoreStore,
        callbacks: Callbacks,
        loader: PackLoader,
        offered: List<String>,
        keeper: ExtrasKeeper? = null,
    ) : this(
        extras = extras,
        keeper = keeper,
        loader = loader,
        runner = runnerFor(shell, extras, callbacks, loader, null),
        offeredApps = { offered },
    ) {
        reportLoadProblems(callbacks)
    }

    /** Public seam for the supervisor — mirrors HookRunner.Callbacks without exposing it. */
    interface Callbacks {
        fun postNotification(
            kind: NoticeKind,
            title: String,
            text: String,
        )

        fun requestMirrorStop()
    }

    /** Each kind is its own notification, so a dock notice never replaces a problem report. */
    enum class NoticeKind {
        PackNotice,
        PackProblem,
    }

    // Worker thread only: when reconcile last tried a restore, so a failing restore is retried on
    // a backoff instead of on every supervisor tick.
    private var lastReconcileAtMs: Long? = null

    private fun reportLoadProblems(callbacks: Callbacks) {
        extras.loadProblem()?.let { problem ->
            callbacks.postNotification(NoticeKind.PackProblem, "System extras need attention", problem)
        }
        loader.loadDevicePack()
        loader.problems().takeIf { it.isNotEmpty() }?.let { problems ->
            callbacks.postNotification(
                NoticeKind.PackProblem,
                "Some packs were not loaded",
                problems.joinToString("\n"),
            )
        }
    }

    /** True while a dock left extras applied that have not been restored and verified. */
    fun hasPendingRestores(): Boolean = extras.trackedExtraIds().isNotEmpty()

    /** Extras whose baselines are still saved, i.e. not yet restored and verified. */
    fun pendingRestoreIds(): Set<String> = extras.trackedExtraIds()

    /**
     * Restore extras left applied while no dock session is active: after a process death, Force
     * stop, reboot, or update while docked, no session end ever runs. Retries a failed restore every
     * [RECONCILE_RETRY_MS] while baselines remain.
     */
    fun reconcile(
        sessionActive: Boolean,
        nowMs: Long,
    ) {
        syncKeeper()
        if (sessionActive || !hasPendingRestores()) return
        val last = lastReconcileAtMs
        if (last != null && nowMs - last < RECONCILE_RETRY_MS) return
        lastReconcileAtMs = nowMs
        val device = devicePack()
        if (device == null) {
            HookEventLog.record("reconcile — restore leftover extras without a device pack")
            runner.restoreTrackedSystemExtras()
            return
        }
        HookEventLog.record("reconcile — restore leftover extras")
        runner.restoreAllSystemExtras(device)
    }

    fun devicePack(): DevicePack? = loader.loadDevicePack()

    fun onDockSessionStarted(
        reason: DockSessionStart,
        settings: MirrorSettings,
    ) {
        val device = devicePack()
        if (device == null) {
            if (hasPendingRestores()) {
                HookEventLog.record("dock session start ($reason) without a device pack")
                runner.restoreTrackedSystemExtras()
                syncKeeper()
            }
            return
        }
        HookEventLog.record("dock session start ($reason)")
        runner.runDockStart(
            device = device,
            offeredApps = offeredApps(),
            enabledHookPackages = settings.hookPackageNames.toSet(),
            enabledSystemExtraIds = settings.enabledSystemExtraIds.toSet(),
            systemExtrasMaster = settings.systemExtrasEnabled,
            realDock = reason == DockSessionStart.Docked,
        )
        syncKeeper()
    }

    fun onDockSessionEnded(
        reason: DockSessionEnd,
        settings: MirrorSettings,
    ) {
        val device = devicePack()
        if (device == null) {
            HookEventLog.record("dock session end ($reason) without a device pack")
            runner.restoreTrackedSystemExtras()
            syncKeeper()
            return
        }
        HookEventLog.record("dock session end ($reason)")
        runner.runDockEnd(
            device = device,
            offeredApps = offeredApps(),
            enabledHookPackages = settings.hookPackageNames.toSet(),
            realUndock = reason == DockSessionEnd.Undocked,
        )
        syncKeeper()
    }

    /**
     * Restore every applied baseline regardless of current toggles. restoreAll drops only extras
     * that wrote successfully and keeps the rest for a later retry, so a failed write never loses
     * the only copy of a baseline.
     */
    fun restoreAllExtras() {
        val device = devicePack()
        if (device == null) {
            HookEventLog.record("restore all extras without a device pack")
            runner.restoreTrackedSystemExtras()
            syncKeeper()
            return
        }
        HookEventLog.record("restore all extras")
        runner.restoreAllSystemExtras(device)
        syncKeeper()
    }

    // The keeper runs exactly while something is applied: started when an extra is, stopped once
    // everything is back.
    private fun syncKeeper() {
        val keeper = keeper ?: return
        if (hasPendingRestores()) keeper.ensureRunning() else keeper.stop()
    }

    private companion object {
        const val RECONCILE_RETRY_MS = 60_000L

        fun runnerFor(
            shell: MirrorShell,
            extras: SystemExtrasRestoreStore,
            callbacks: Callbacks,
            loader: PackLoader,
            support: SystemExtraSupport?,
        ): HookRunner {
            val privileged = PrivilegedHookShell(shell)
            return HookRunner(
                loader.loadActionCatalog(),
                privileged,
                extras,
                object : HookRunner.Callbacks {
                    override fun postNotification(
                        title: String,
                        text: String,
                    ) = callbacks.postNotification(NoticeKind.PackNotice, title, text)

                    override fun requestMirrorStop() = callbacks.requestMirrorStop()
                },
                support ?: SystemExtraSupport(privileged),
            )
        }
    }
}
