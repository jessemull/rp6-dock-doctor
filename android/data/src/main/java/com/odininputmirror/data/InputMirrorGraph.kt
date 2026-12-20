package com.odininputmirror.data

import android.content.Context
import android.os.SystemClock
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.data.pack.PackLoader
import com.odininputmirror.data.pack.RumbleBridge
import com.odininputmirror.data.pack.SystemExtrasRestoreStore
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.ResolvedProfile
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MappingRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.repository.ProfileRepository
import com.odininputmirror.domain.usecase.GetConnectedDevicesUseCase
import com.odininputmirror.domain.usecase.GetMirrorStatusUseCase
import com.odininputmirror.domain.usecase.ResolveAutoMirrorDecisionUseCase
import com.odininputmirror.domain.usecase.SetAutoMirrorEnabledUseCase
import com.odininputmirror.domain.usecase.SetComboHoldKillAppEnabledUseCase
import com.odininputmirror.domain.usecase.SetHomeAsBackEnabledUseCase
import com.odininputmirror.domain.usecase.SetManualExternalControllerUseCase
import com.odininputmirror.domain.usecase.SetManualInternalControllerUseCase
import com.odininputmirror.domain.usecase.SetVirtualMouseEnabledUseCase
import com.odininputmirror.domain.usecase.StartMirrorUseCase
import com.odininputmirror.domain.usecase.StopMirrorUseCase
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class InputMirrorGraph private constructor(
    context: Context,
    forceDockMode: Boolean,
) {
    private val appContext = context.applicationContext

    // The mirror runs entirely through the stock firmware's PServerBinder service, which runs
    // commands as root without Magisk or su. On a
    // device that doesn't ship it, [isSupportedDevice] is false and the app surfaces that instead
    // of running.
    private val shell: MirrorShell =
        PServerShell(appContext).also { pserverShell ->
            Thread({ pserverShell.sweepReadStaging() }, "pserver-staging-sweep").start()
        }

    /** True when this device ships the PServerBinder service the mirror needs. */
    val isSupportedDevice: Boolean get() = shell.isAvailable

    /** True when the firmware publishes PServerBinder but it does not answer (Odin 2 Mini). */
    val isServiceUnresponsive: Boolean get() = shell.isRegisteredButUnresponsive

    val settingsRepository: MirrorSettingsRepository = AndroidMirrorSettingsRepository(appContext)
    val runtimeRepository: MirrorRuntimeRepository = AndroidMirrorRuntimeRepository(appContext)
    val dockStateRepository: DockStateRepository = AndroidDisplayDockStateRepository(appContext, forceDockMode)
    private val files = InputMirrorFiles(appContext)
    private val rootProcess =
        RootMirrorProcessRepository(
            mirrorRuntimeRepository = runtimeRepository,
            files = files,
            shell = shell,
        )
    val processRepository: MirrorProcessRepository = rootProcess

    // Read only to migrate what the old editor saved; ControllerProfiles clears it once carried over.
    val mappingRepository: MappingRepository = AndroidMappingRepository(appContext)
    val profileRepository: ProfileRepository = AndroidProfileRepository(appContext)
    private val learnedHandheldStore = LearnedHandheldStore(appContext)

    val inputDeviceRepository: InputDeviceRepository =
        AndroidInputDeviceRepository(
            shell = shell,
            manualInternalGuidProvider = { settingsRepository.getSettings().manualInternalGuid },
            hiddenSourcePathProvider = { runtimeRepository.getRuntime().source },
            hiddenExtraSourcesProvider = { runtimeRepository.getRuntime().startedExtraPads.map { it.source } },
            mirrorRunningProvider = { processRepository.isRunning() },
            // What the last start asked to hide, plus its source, which the daemon may hide itself.
            // Stale after a stop, which is harmless: a node counted present that is not only keeps one
            // pair out of the inference, it never adds a wrong vendor.
            hiddenNodesProvider = {
                runtimeRepository.getRuntime().let { it.startedHideNodes.toSet() + listOfNotNull(it.source) }
            },
            learnedVendorProvider = learnedHandheldStore::firmwareVendor,
            onLearnedVendorChanged = learnedHandheldStore::setFirmwareVendor,
        )

    // Profiles from the user, the bundled SDL_GameControllerDB (see third-party/gamecontrollerdb) or
    // the firmware, resolved on every push. The asset is read at most once per controller.
    private val controllerProfiles =
        ControllerProfiles(
            databaseLines = {
                appContext.assets
                    .open("gamecontrollerdb.txt")
                    .bufferedReader()
                    .readLines()
                    .asSequence()
            },
            devices = inputDeviceRepository,
            profiles = profileRepository,
            legacy = mappingRepository,
            warn = { AppLog.w("ControllerProfiles", it) },
        )

    /**
     * The binding table for the controller behind [key], read through [sourcePath]. BLOCKS on /proc
     * reads. Never throws: a failure forwards the pad untouched rather than refusing to mirror it.
     */
    fun bindingsFor(
        key: MappingKey,
        sourcePath: String,
    ): ControllerMapping =
        runCatching { controllerProfiles.bindingsFor(key, sourcePath) }.getOrElse { failure ->
            AppLog.w("ControllerProfiles", "Could not resolve a profile for ${key.value}", failure)
            ControllerMapping()
        }

    /** Where the profile the last push used for [key] came from; null before any push. */
    fun profileSource(key: MappingKey): ProfileSource? = controllerProfiles.lastSource(key)

    /** The profile the last push used for [key], to prefill the wizard with; null before any push. */
    fun currentProfile(key: MappingKey): ResolvedProfile? = controllerProfiles.lastProfile(key)

    /**
     * The shareable diagnostics text: device, status, every input device, the kernel's view, the
     * daemon's output and the app log. BLOCKS on privileged reads, so never on the main thread.
     */
    fun buildDiagnosticsReport(appSummary: String): String = DiagnosticsReport(this, shell, files).build(appSummary)

    /** Forget the app log and the daemon output, for a clean capture of the next attempt. */
    fun clearLogs() {
        AppLog.clear()
        // Truncated, not deleted: a running daemon holds it open in append mode, and would go on
        // writing into an unlinked file nobody can read until its next launch.
        runCatching { if (files.daemonLogFile.exists()) files.daemonLogFile.writeText("") }
            .onFailure { AppLog.w("InputMirrorGraph", "Could not truncate the daemon log", it) }
        files.previousDaemonLogFile.delete()
    }

    val getConnectedDevices = GetConnectedDevicesUseCase(inputDeviceRepository)
    val startMirror =
        StartMirrorUseCase(
            processRepository,
            runtimeRepository,
            nowMillis = { SystemClock.elapsedRealtime() },
        )
    val stopMirror = StopMirrorUseCase(processRepository, runtimeRepository)
    val getMirrorStatus =
        GetMirrorStatusUseCase(processRepository, settingsRepository, runtimeRepository, dockStateRepository)
    val setHomeAsBackEnabled = SetHomeAsBackEnabledUseCase(settingsRepository)
    val setComboHoldKillAppEnabled = SetComboHoldKillAppEnabledUseCase(settingsRepository)
    val setVirtualMouseEnabled = SetVirtualMouseEnabledUseCase(settingsRepository)
    val setAutoMirrorEnabled = SetAutoMirrorEnabledUseCase(settingsRepository)
    val setManualInternalController = SetManualInternalControllerUseCase(settingsRepository)
    val setManualExternalController = SetManualExternalControllerUseCase(settingsRepository)
    val resolveAutoMirrorDecision = ResolveAutoMirrorDecisionUseCase()

    val packLoader = PackLoader(appContext)
    val rumbleBridge = RumbleBridge(processRepository)
    val bondedGamepadReconnecter = BondedGamepadReconnecter(appContext, shell)

    fun dockPadHookOrchestrator(callbacks: DockPadHookOrchestrator.Callbacks): DockPadHookOrchestrator =
        DockPadHookOrchestrator(appContext, shell, callbacks)

    // Daemon start, stop and heal, the Bluetooth allowlist write, and a product reset all take this,
    // so a supervisor tick and a reset never interleave.
    private val daemonLock = ReentrantLock()

    /**
     * Bumped by every product reset and Restore stock. A supervisor tick that read settings before
     * either must not start the daemon or rewrite the allowlist from what it read.
     */
    @Volatile
    var resetGeneration = 0L
        private set

    fun <T> withDaemonLock(block: () -> T): T = daemonLock.withLock(block)

    /**
     * Undo every system change: stop the daemon, put hidden nodes back, restore and verify dock
     * extras, and finish an interrupted Bluetooth bounce. Turns the master switch off first, or the
     * supervisor would start forwarding and reapply extras on its next docked tick. Other settings
     * are kept. BLOCKS on privileged calls, Bluetooth for up to ten seconds.
     */
    fun restoreStock(): RestoreStock.Report =
        withDaemonLock {
            settingsRepository.setMasterEnabled(false)
            resetGeneration += 1
            RestoreStock(
                privilegedAvailable = { shell.isAvailable },
                stopDaemon = {
                    stopMirror()
                    rootProcess.isDaemonGone()
                },
                healHiddenNodes = rootProcess::healNow,
                restoreExtras = ::restoreExtrasForStock,
                finishBluetooth = bondedGamepadReconnecter::completePendingEnable,
            ).run().also { report ->
                report.steps.forEach { step ->
                    AppLog.i("RestoreStock", "${if (step.ok) "OK" else "FAIL"} ${step.name}: ${step.detail}")
                }
            }
        }

    private fun restoreExtrasForStock(): RestoreStock.ExtrasOutcome {
        val hooks =
            dockPadHookOrchestrator(
                object : DockPadHookOrchestrator.Callbacks {
                    override fun postNotification(
                        title: String,
                        text: String,
                    ) = Unit

                    override fun requestMirrorStop() = Unit
                },
            )
        if (!hooks.hasPendingRestores()) return RestoreStock.ExtrasOutcome.NothingSaved
        if (hooks.devicePack() == null) return RestoreStock.ExtrasOutcome.NoDevicePack
        hooks.onMasterDisabled(settingsRepository.getSettings())
        val remaining = SystemExtrasRestoreStore.trackedExtraIds()
        return if (remaining.isEmpty()) {
            RestoreStock.ExtrasOutcome.Restored
        } else {
            RestoreStock.ExtrasOutcome.Remaining(remaining)
        }
    }

    /**
     * Restore stock, then return settings, controller slots, mappings, and the Bluetooth pad list to
     * defaults. Setup stays done, so the wizard does not reopen on the next launch. BLOCKS on
     * privileged calls.
     *
     * Throws before anything is cleared when a system change could not be undone: clearing would,
     * for one, turn the extras toggle off while the extra is still applied.
     */
    fun resetProduct(): Unit =
        withDaemonLock {
            restoreStock().firstResetBlocker?.let { step ->
                error("${step.name}: ${step.detail} Forwarding is off; settings were not reset. Try again.")
            }
            settingsRepository.resetToDefaults()
            runtimeRepository.clear()
            settingsRepository.setSetupCompleted(true)
            controllerProfiles.forgetResolved()
            bondedGamepadReconnecter.forgetPads()
            resetGeneration += 1
        }

    companion object {
        @Volatile
        private var shared: InputMirrorGraph? = null

        /**
         * The one graph for this process.
         *
         * The supervisor service and the screen both need it, and building two was not free: each
         * carried its own [PServerExec] — hence its own cached binder and its own "does this device
         * answer" verdict, which costs a blocking transact to establish — and its own
         * [ControllerProfiles], whose database cache and last resolved sources could then disagree
         * with the other's. One graph pays each of those once.
         *
         * [forceDockMode] is honoured from whoever builds it first. That is not a race in practice:
         * both callers pass the same build flag, and the screen already depends on agreeing with the
         * supervisor about whether a dock is present.
         */
        fun of(
            context: Context,
            forceDockMode: Boolean,
        ): InputMirrorGraph =
            shared ?: synchronized(this) {
                shared ?: InputMirrorGraph(context, forceDockMode).also { shared = it }
            }
    }
}

/**
 * True when this device ships the PServerBinder service the mirror needs (root without Magisk or su).
 *
 * Answering costs a real transact the first time, so it goes through the shared [PServerExec] and is
 * cached from then on. It also BLOCKS, which is why nothing on the main thread should ask: the
 * supervisor establishes this on its worker and the screen on an IO dispatcher.
 */
fun isPServerSupported(): Boolean = PServerExec.shared.isAvailable
