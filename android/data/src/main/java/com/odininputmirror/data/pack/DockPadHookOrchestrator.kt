package com.odininputmirror.data.pack

import android.content.Context
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.pack.DevicePack

/**
 * Loads packs and runs [HookRunner] on TvPad enter/exit. A `mirror.stop` action is forwarded to the
 * supervisor via [Callbacks]; hooks cannot start forwarding, which ModeController owns.
 */
class DockPadHookOrchestrator internal constructor(
    context: Context,
    shell: MirrorShell,
    private val extras: SystemExtrasRestoreStore,
    private val callbacks: Callbacks,
) {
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

    private val appContext = context.applicationContext
    private val loader = PackLoader(appContext)
    private val catalog = loader.loadActionCatalog()
    private val privileged = PrivilegedHookShell(shell)
    private val runner =
        HookRunner(
            catalog,
            privileged,
            extras,
            object : HookRunner.Callbacks {
                override fun postNotification(
                    title: String,
                    text: String,
                ) = callbacks.postNotification(NoticeKind.PackNotice, title, text)

                override fun requestMirrorStop() = callbacks.requestMirrorStop()
            },
        )
    private val packageManager = appContext.packageManager

    // Worker thread only: when reconcile last tried a restore, so a failing restore is retried on
    // a backoff instead of on every supervisor tick.
    private var lastReconcileAtMs: Long? = null

    init {
        extras.loadProblem()?.let { problem ->
            callbacks.postNotification(NoticeKind.PackProblem, "System extras need attention", problem)
        }
        loader.loadDevicePack()
        loader.loadEmulatorPacks()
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
     * Restore extras left applied while the device is not in TV-pad mode: after a process death,
     * Force stop, reboot, or update while docked, no undock transition ever runs, and the first
     * tick after a start sees no transition either. Retries a failed restore every
     * [RECONCILE_RETRY_MS] while baselines remain.
     */
    fun reconcile(
        current: PadMode,
        nowMs: Long,
    ) {
        if (current == PadMode.TvPad || !hasPendingRestores()) return
        val last = lastReconcileAtMs
        if (last != null && nowMs - last < RECONCILE_RETRY_MS) return
        lastReconcileAtMs = nowMs
        val device = devicePack() ?: return
        HookEventLog.record("reconcile — restore leftover extras")
        runner.restoreAllSystemExtras(device)
    }

    fun devicePack(): DevicePack? = loader.loadDevicePack()

    fun installedEmulators() = installedEmulatorPacks(packageManager, loader)

    fun onPadModeChanged(
        previous: PadMode?,
        current: PadMode,
        settings: MirrorSettings,
    ) {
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
        // Restore every applied baseline regardless of current toggles. restoreAll already
        // drops only extras that wrote successfully and keeps the rest for a later retry —
        // do not clearAll() here or a failed write loses the only copy of the baseline.
        runner.restoreAllSystemExtras(device)
    }

    private companion object {
        const val RECONCILE_RETRY_MS = 60_000L
    }
}
