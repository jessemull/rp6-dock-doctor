package com.odininputmirror.data

import android.content.Context
import android.os.SystemClock
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.data.pack.PackLoader
import com.odininputmirror.data.pack.SystemExtraSupport
import com.odininputmirror.data.pack.SystemExtrasRestoreStore
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.ResolvedProfile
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
) {
    private val appContext = context.applicationContext

    // The mirror runs entirely through the stock firmware's PServerBinder service, which runs
    // commands as root without Magisk or su. On a device that doesn't ship it, [isSupportedDevice]
    // is false and the app surfaces that instead of running.
    private val shell: MirrorShell =
        PServerShell(appContext).also { pserverShell ->
            Thread({ pserverShell.sweepReadStaging() }, "pserver-staging-sweep").start()
        }

    /** True when this device ships the PServerBinder service the mirror needs. */
    val isSupportedDevice: Boolean get() = shell.isAvailable

    /** Why [isSupportedDevice] is false, or Available. Blocks on the same probe. */
    val privilegedStatus: PrivilegedServiceStatus get() = shell.status

    val settingsRepository: MirrorSettingsRepository = AndroidMirrorSettingsRepository(appContext)
    val runtimeRepository: MirrorRuntimeRepository = AndroidMirrorRuntimeRepository(appContext)
    val dockStateRepository: DockStateRepository = AndroidDisplayDockStateRepository(appContext, forceDockMode)
    private val files = InputMirrorFiles(appContext)
    private val rootProcess =
        RootMirrorProcessRepository(
            mirrorRuntimeRepository = runtimeRepository,
            files = files,
            nodeUniqs = { androidInputDevices.nodeUniqs() },
            shell = shell,
        )
    val processRepository: MirrorProcessRepository = rootProcess

    val profileRepository: ProfileRepository = AndroidProfileRepository(appContext)
    private val learnedHandheldStore = LearnedHandheldStore(appContext)

    private val androidInputDevices =
        AndroidInputDeviceRepository(
            shell = shell,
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

    /**
     * How Player [player]'s controller, read from [sourcePath], plays: with no remaps, what the setup
     * screen navigates by; [withRemaps], what docked play sends. Null when either side cannot be
     * read. Never throws.
     */
    fun meaningFor(
        key: MappingKey,
        sourcePath: String,
        player: Int,
        withRemaps: Boolean = false,
    ): ControllerMeaning? =
        runCatching { inputDeviceRepository.inOneRead { readMeaning(key, sourcePath, player, withRemaps) } }
            .getOrElse { failure ->
                AppLog.w(
                    "ControllerProfiles",
                    "Could not read how ${DiagnosticsReport.maskAddresses(key.value)} plays",
                    failure,
                )
                null
            }

    private fun readMeaning(
        key: MappingKey,
        sourcePath: String,
        player: Int,
        withRemaps: Boolean,
    ): ControllerMeaning? {
        val read = inputDeviceRepository.readNodeLayout(sourcePath) ?: return null
        val target = (if (player > 1) DOCK_PAD_TRAITS else inputDeviceRepository.targetTraits()) ?: return null
        val mapping =
            if (player > 1) {
                controllerProfiles.dockPadBindingsFor(key, sourcePath, withRemaps)
            } else {
                controllerProfiles.bindingsFor(key, sourcePath, withRemaps)
            }
        return ControllerMeaning(
            mapping,
            read.axes,
            target.axes,
            mappingSlots(target),
            userProfile = controllerProfiles.playsUserProfile(key, sourcePath),
        )
    }

    /**
     * What the setup screens need to know about Player [player]'s controller, read from [sourcePath].
     * BLOCKS on one privileged read. Never throws.
     */
    fun readPad(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading =
        inputDeviceRepository.inOneRead {
            PadReading(
                faceLink = faceLink(key),
                meaning = meaningFor(key, sourcePath, player),
                layout = runCatching { inputDeviceRepository.readNodeLayout(sourcePath) }.getOrNull(),
                profile =
                    runCatching { controllerProfiles.profileFor(key, sourcePath, dockPad = player > 1) }.getOrNull(),
            )
        }

    /** The profile the last push used for [key], to prefill the wizard with; null before any push. */
    fun currentProfile(key: MappingKey): ResolvedProfile? = controllerProfiles.lastProfile(key)

    /** Screen names of the face buttons behind [key], or no conversion when they cannot be read. */
    fun faceLink(key: MappingKey): FaceLink =
        runCatching { controllerProfiles.faceLink(key) }.getOrElse { failure ->
            AppLog.w(
                "ControllerProfiles",
                "Could not place the face buttons of ${DiagnosticsReport.maskAddresses(key.value)}",
                failure,
            )
            FaceLink.NONE
        }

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

    private val extrasStore by lazy {
        SystemExtrasRestoreStore(
            File(appContext.filesDir, "system_extras_baselines.json"),
            restorePlanFile = files.restorePlanFile,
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
                learnedHandheldStore.setFirmwareVendor(null)
            },
        )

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
