package com.odininputmirror.data

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.odininputmirror.data.pack.ChargingWatch
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.data.pack.PackLoader
import com.odininputmirror.data.pack.SystemExtraSupport
import com.odininputmirror.data.pack.SystemExtrasRestoreStore
import com.odininputmirror.data.pack.autoCloseApps
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.repository.ProfileRepository
import com.odininputmirror.domain.usecase.DaemonLock
import com.odininputmirror.domain.usecase.GetConnectedDevicesUseCase
import com.odininputmirror.domain.usecase.GetMirrorStatusUseCase
import com.odininputmirror.domain.usecase.ResetProductUseCase
import com.odininputmirror.domain.usecase.SetDockControllerUseCase
import com.odininputmirror.domain.usecase.SetHomeAsBackEnabledUseCase
import com.odininputmirror.domain.usecase.SetManualInternalControllerUseCase
import com.odininputmirror.domain.usecase.SetSelectL1BackEnabledUseCase
import com.odininputmirror.domain.usecase.SetSelectR1HomeEnabledUseCase
import com.odininputmirror.domain.usecase.SetVirtualMouseEnabledUseCase
import com.odininputmirror.domain.usecase.StartMirrorUseCase
import com.odininputmirror.domain.usecase.StopMirrorUseCase
import com.odininputmirror.domain.usecase.TurnOffUseCase
import com.odininputmirror.domain.usecase.UndoSystemChanges
import java.io.File

/**
 * Everything the app's screens and its supervisor share, built once per process by the
 * application and handed to each of them.
 *
 * One graph pays each costly thing once: a single [PServerExec] verdict (a blocking transact to
 * establish), one [ControllerProfiles] cache, one extras baseline store, and one [DaemonLock].
 */
class InputMirrorGraph(
    context: Context,
    forceDockMode: Boolean,
    // These stand in for the handheld in tests that count what an action asks of it.
    privilegedShell: MirrorShell? = null,
    nodeExists: (String) -> Boolean = { File(it).exists() },
    makeFifo: (String) -> Unit = ::makeOwnFifo,
    readKeyLayout: (String) -> String? = ::readKeyLayoutFile,
) {
    private val appContext = context.applicationContext

    // The mirror runs entirely through the stock firmware's PServerBinder service, which runs
    // commands as root without Magisk or su. On a device that doesn't ship it, [isSupportedDevice]
    // is false and the app surfaces that instead of running.
    private val shell: MirrorShell =
        privilegedShell ?: PServerShell(appContext).also { pserverShell ->
            Thread({ pserverShell.sweepReadStaging() }, "pserver-staging-sweep").start()
        }

    /** True when this device ships the PServerBinder service the mirror needs. */
    val isSupportedDevice: Boolean get() = shell.isAvailable

    /** Why [isSupportedDevice] is false, or Available. Blocks on the same probe. */
    val privilegedStatus: PrivilegedServiceStatus get() = shell.status

    /** Whether this handheld has M1 and M2. Known from its model, so nothing is read. */
    val hasRearKeys: Boolean = hasRearKeys(Build.MODEL.orEmpty())

    private val storedSettings = AndroidMirrorSettingsRepository(appContext)
    val settingsRepository: MirrorSettingsRepository = storedSettings
    val runtimeRepository: MirrorRuntimeRepository = AndroidMirrorRuntimeRepository(appContext)
    val dockStateRepository: DockStateRepository = AndroidDisplayDockStateRepository(appContext, forceDockMode)
    private val files = InputMirrorFiles(appContext, makeFifo)
    private val rootProcess =
        RootMirrorProcessRepository(
            mirrorRuntimeRepository = runtimeRepository,
            files = files,
            nodeUniqs = { androidInputDevices.inKnownRead { androidInputDevices.nodeUniqs() } },
            shell = shell,
        )
    val processRepository: MirrorProcessRepository = rootProcess

    val profileRepository: ProfileRepository = AndroidProfileRepository(appContext)
    private val learnedHandheldStore = LearnedHandheldStore(appContext)

    private val androidInputDevices =
        AndroidInputDeviceRepository(
            shell = shell,
            pathExists = nodeExists,
            keyLayouts = KeyLayoutFiles(readKeyLayout),
            manualInternalGuidProvider = { settingsRepository.getSettings().manualInternalGuid },
            manualInternalIdProvider = { settingsRepository.getSettings().manualInternalId },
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
            rearKeys = hasRearKeys,
        )
    val inputDeviceRepository: InputDeviceRepository = androidInputDevices

    // Profiles from the user, the bundled SDL_GameControllerDB (see third-party/gamecontrollerdb) or
    // the firmware, resolved on every push. What is read from the asset is cached per controller identity,
    // which includes the /dev/input path, so a pad that returns on a new node is looked up again.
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
            AppLog.w(
                "ControllerProfiles",
                "Could not resolve a profile for ${DiagnosticsReport.maskAddresses(key.value)}",
                failure,
            )
            ControllerMapping()
        }

    /** [bindingsFor], compiled for a Dock Pad (Players 2–4). Never throws. */
    fun dockPadBindingsFor(
        key: MappingKey,
        sourcePath: String,
    ): ControllerMapping =
        runCatching { controllerProfiles.dockPadBindingsFor(key, sourcePath) }.getOrElse { failure ->
            AppLog.w(
                "ControllerProfiles",
                "Could not resolve a Dock Pad profile for ${DiagnosticsReport.maskAddresses(key.value)}",
                failure,
            )
            ControllerMapping()
        }

    /** Where the profile the last push used for [key] came from; null before any push. */
    fun profileSource(key: MappingKey): ProfileSource? = controllerProfiles.lastSource(key)

    private val padReader = PadReader(inputDeviceRepository, controllerProfiles)

    /** See [PadReader.meaningFor]. */
    fun meaningFor(
        key: MappingKey,
        sourcePath: String,
        player: Int,
        withRemaps: Boolean = false,
    ): ControllerMeaning? = padReader.meaningFor(key, sourcePath, player, withRemaps)

    /** See [PadReader.readPad]. */
    fun readPad(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading = padReader.readPad(key, sourcePath, player)

    /** See [PadReader.playing]. */
    fun playing(
        key: MappingKey,
        player: Int,
        reading: PadReading,
    ): ControllerMeaning? = padReader.playing(key, player, reading)

    /** Drop what earlier pushes resolved, after a pad's profiles or remaps were cleared. */
    fun forgetResolvedProfiles() = controllerProfiles.forgetResolved()

    /**
     * The shareable diagnostics text: device and firmware, status, the daemon's state, every input
     * device, the kernel's view, the daemon's output and the app log. BLOCKS on privileged reads,
     * so never on the main thread.
     */
    fun buildDiagnosticsReport(appSummary: String): String =
        DiagnosticsReport(
            shell = shell,
            files = files,
            settings = settingsRepository,
            dock = dockStateRepository,
            process = processRepository,
            devices = inputDeviceRepository,
            extrasBaselines = extrasStore::rawFile,
            bounceCounters = bondedGamepadReconnecter::bounceSummary,
            kernelText = androidInputDevices::kernelText,
        ).build(appSummary)

    /** Forget the app log, the hook events and the daemon output, for a clean capture of the next attempt. */
    fun clearLogs() {
        AppLog.clear()
        // Truncated, not deleted: a running daemon holds it open in append mode, and would go on
        // writing into an unlinked file nobody can read until its next launch.
        runCatching { if (files.daemonLogFile.exists()) files.daemonLogFile.writeText("") }
            .onFailure { AppLog.w("InputMirrorGraph", "Could not truncate the daemon log", it) }
        files.previousDaemonLogFile.delete()
        HookEventLog.clear()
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
    val setSelectR1HomeEnabled = SetSelectR1HomeEnabledUseCase(settingsRepository)
    val setSelectL1BackEnabled = SetSelectL1BackEnabledUseCase(settingsRepository)
    val setVirtualMouseEnabled = SetVirtualMouseEnabledUseCase(settingsRepository)
    val setDockController = SetDockControllerUseCase(settingsRepository)
    val setManualInternalController = SetManualInternalControllerUseCase(settingsRepository)

    val packLoader = PackLoader(appContext)
    val bondedGamepadReconnecter = BondedGamepadReconnecter(appContext, shell)
    val sessionChoices = SessionChoiceStore(appContext)
    val seenPads = SeenPads(appContext.getSharedPreferences(SeenPads.PREFS, Context.MODE_PRIVATE))
    val padLayouts = PadLayouts(appContext.getSharedPreferences(PadLayouts.PREFS, Context.MODE_PRIVATE))
    val padNames = PadNames(appContext.getSharedPreferences(PadNames.PREFS, Context.MODE_PRIVATE))
    val padBatteries = PadBatteries(GattBatteryReader(appContext)::read)

    private val extrasStore by lazy {
        SystemExtrasRestoreStore(
            File(appContext.filesDir, "system_extras_baselines.json"),
            restorePlanFile = files.restorePlanFile,
            charging =
                ChargingWatch().apply { start(appContext, packLoader.loadDevicePack()?.chargingRewrites.orEmpty()) },
        )
    }

    private val extrasKeeper by lazy { ExtrasKeeper(files, shell) }

    val systemExtraSupport = SystemExtraSupport(shell)

    fun dockPadHookOrchestrator(callbacks: DockPadHookOrchestrator.Callbacks): DockPadHookOrchestrator =
        DockPadHookOrchestrator(
            appContext,
            shell,
            extrasStore,
            callbacks,
            packLoader,
            extrasKeeper,
            systemExtraSupport,
        )

    val daemonLock = DaemonLock()

    val turnOff =
        TurnOffUseCase(
            lock = daemonLock,
            settings = settingsRepository,
            restore =
                UndoSystemChanges(
                    serviceStatus = { shell.status },
                    stopDaemon = {
                        stopMirror()
                        rootProcess.isDaemonGone()
                    },
                    healHiddenNodes = rootProcess::healNow,
                    restoreExtras = ::restoreExtrasForUndo,
                    finishBluetooth = { bondedGamepadReconnecter.completePendingEnable() },
                    warn = { message, error -> AppLog.w(RESTORE_TAG, message, error) },
                ),
            log = { AppLog.i(RESTORE_TAG, it) },
            forgetSessionChoice = { sessionChoices.choice = null },
        )

    val resetProduct =
        ResetProductUseCase(
            lock = daemonLock,
            turnOff = turnOff,
            settings = settingsRepository,
            runtime = runtimeRepository,
            forgetLearned = {
                controllerProfiles.forgetResolved()
                bondedGamepadReconnecter.forgetPads()
                seenPads.clear()
                padLayouts.clear()
                padNames.clear()
                learnedHandheldStore.setFirmwareVendor(null)
                androidInputDevices.controllersChanged()
            },
        )

    val backupFiles =
        BackupFiles(
            shell,
            // The folder itself, past the view of it that hides other apps' files.
            "/data/media/${Process.myUid() / UIDS_PER_USER}/Download/$DOWNLOAD_FOLDER",
        )

    val backup =
        SettingsBackup(
            settingsPrefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            layoutPrefs = appContext.getSharedPreferences(PadLayouts.PREFS, Context.MODE_PRIVATE),
            namePrefs = appContext.getSharedPreferences(PadNames.PREFS, Context.MODE_PRIVATE),
            settings = storedSettings,
            closable = {
                autoCloseApps(appContext.packageManager, appContext.packageName).map { it.packageName }.toSet()
            },
            extras = { packLoader.loadDevicePack()?.systemExtras.orEmpty() },
        )

    /** Puts [checked] in place of the settings, mappings and names; the supervisor's next tick acts on them. */
    fun restoreBackup(checked: SettingsBackup.Checked) {
        val started = System.nanoTime()
        daemonLock.withLock { backup.restore(checked) }
        controllerProfiles.forgetResolved()
        padNames.notifyChanged()
        AppLog.i(
            "SettingsBackup",
            "Settings restored from a backup in ${(System.nanoTime() - started) / NANOS_PER_MS} ms",
        )
    }

    private fun restoreExtrasForUndo(): UndoSystemChanges.ExtrasOutcome {
        val hooks =
            dockPadHookOrchestrator(
                object : DockPadHookOrchestrator.Callbacks {
                    override fun postNotification(notice: HookAction) = Unit

                    override fun postProblem(problem: DockPadHookOrchestrator.PackProblem) = Unit

                    override fun requestMirrorStop() = Unit
                },
            )
        return restoreSavedExtras(hooks)
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000
        const val UIDS_PER_USER = 100_000
        const val RESTORE_TAG = "UndoSystemChanges"
    }
}

/**
 * Write every saved extra back, for Turn Off and Reset. No device pack is needed: each baseline
 * records its own permit.
 */
internal fun restoreSavedExtras(hooks: DockPadHookOrchestrator): UndoSystemChanges.ExtrasOutcome {
    val saved = hooks.hasPendingRestores()
    if (saved) hooks.restoreAllExtras()
    val remaining = hooks.pendingRestoreIds()
    val problem = hooks.baselineProblem()
    val names =
        hooks
            .devicePack()
            ?.systemExtras
            .orEmpty()
            .associate { it.id to it.label }
    return when {
        remaining.isNotEmpty() ->
            UndoSystemChanges.ExtrasOutcome.Remaining(remaining.map { names[it] ?: it }.toSet())
        problem != null -> UndoSystemChanges.ExtrasOutcome.NotLoaded(problem)
        saved -> UndoSystemChanges.ExtrasOutcome.Restored
        else -> UndoSystemChanges.ExtrasOutcome.NothingSaved
    }
}
