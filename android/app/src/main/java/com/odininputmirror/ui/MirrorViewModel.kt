package com.odininputmirror.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadNames
import com.odininputmirror.data.nameOf
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.selectPlayerOne
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.usecase.heldPlayerOne
import com.odininputmirror.startSupervisor
import com.odininputmirror.ui.profile.ControllerTestController
import com.odininputmirror.ui.profile.MappingWizardController
import com.odininputmirror.ui.profile.NavSession
import com.odininputmirror.ui.profile.PadLayoutController
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.profile.RawNavigator
import com.odininputmirror.ui.profile.RemapController
import com.odininputmirror.ui.profile.SetupNavigation
import com.odininputmirror.ui.profile.SetupPressSource
import com.odininputmirror.ui.profile.UndockedSetup
import com.odininputmirror.ui.profile.shownName
import com.odininputmirror.wakeSupervisor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class MirrorUiState(
    val devices: List<ControllerDevice> = emptyList(),
    val localDevice: ControllerDevice? = null,
    val externalDevice: ControllerDevice? = null,
    val enabled: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    // One thing an action wants to tell the user, shown once in a snackbar, then cleared.
    val message: String? = null,
    val homeAsBack: Boolean = false,
    val selectR1Home: Boolean = true,
    val dockController: DockController = DockController.External,
    val restartWaiting: Boolean = false,
    val docked: Boolean = false,
    val manualInternalGuid: String? = null,
    val manualInternalId: String? = null,
    val unsupported: Boolean = false,
    // The controller the setup screen is open for: 1, or a Dock Pad's player number.
    val setupPlayer: Int = 1,
    /** The controller asked for, which [setupPlayer] follows once it has been read. */
    val setupChosenPlayer: Int = 1,
    // The setup screen reads its pad through Android, with no mirror running.
    val setupUndocked: Boolean = false,
    // The setup screen is up from the moment it is asked for, reading the controller until it is ready.
    val setupShown: Boolean = false,
    // The controller's name, known before it is read, so the setup screen's title never waits.
    val setupName: String = "",
    // Assigned connected pads the mapping screen can switch to from its title.
    val setupPads: List<SetupPadChoice> = emptyList(),
    val setupFaceLink: FaceLink = FaceLink.NONE,
    // The controller the setup screen is open for has been turned off or has gone to sleep.
    val setupDisconnected: Boolean = false,
    // Why [unsupported] is true. A service that is published but never answers (Odin 2 Mini) is
    // told apart from an absent one: "your device does not have it" would be wrong for that owner.
    val serviceStatus: PrivilegedServiceStatus? = null,
    val virtualMouse: Boolean = false,
    val selectL1Back: Boolean = true,
    val padMode: PadMode? = null,
    // Docked with the app on; the per-dock switch only exists then.
    val inDockSession: Boolean = false,
    // This dock plays with this instead of [dockController]; cleared when the dock ends.
    val sessionChoice: DockController? = null,
    val masterEnabled: Boolean = true,
    // Settings stamped with a newer schema than this build knows: nothing privileged runs until reset.
    val settingsTooNew: Boolean = false,
    // Why resetting those settings failed, shown in their dialog.
    val settingsResetError: String? = null,
    // The running daemon does not speak this build's protocol, and a relaunch did not fix it.
    val daemonIncompatible: Boolean = false,
    // The notification's words while it reports a problem.
    val problem: Int? = null,
    // Forwarding was asked to start and could not; the supervisor keeps retrying.
    val startFailed: Boolean = false,
    // The daemon runs Players 2–4 only, because Controller 1 is not connected.
    val playersTwoToFourOnly: Boolean = false,
    // The connected controllers that have a player, for the Dock tab.
    val dockPads: List<DockPlayer> = emptyList(),
    // Names to show instead of the reported ones, by stable id.
    val padLabels: Map<String, String> = emptyMap(),
    // The pads the daemon holds, Controller 1 included while the Retroid's controls play. None of them
    // can be picked as the built-in controller.
    val forwardedPaths: List<String> = emptyList(),
    // Null until read: the first-run wizard opens only once this says setup never finished.
    val setupCompleted: Boolean? = null,
    val setupSaveError: String? = null,
)

/** One pad the mapping screen's title can switch to. */
data class SetupPadChoice(
    val player: Int,
    val name: String,
    /** The controller's model, which its drawing is remembered by. */
    val model: String? = null,
    val rename: RenameTarget? = null,
)

/** The graph calls of [MirrorViewModel] that a test has to control or fail. */
class MirrorDependencies(
    val privilegedStatus: () -> PrivilegedServiceStatus,
    val setHomeAsBack: (Boolean) -> Unit,
    val setSelectR1Home: (Boolean) -> Unit,
    val setVirtualMouse: (Boolean) -> Unit,
    val setSelectL1Back: (Boolean) -> Unit,
    val setDockController: (DockController) -> Unit,
    val setManualInternalController: (String?, String?) -> Unit,
    val setSetupCompleted: (Boolean) -> Unit,
    val resetProduct: () -> PrivilegedResult<Unit>,
) {
    companion object {
        fun from(graph: InputMirrorGraph) =
            MirrorDependencies(
                privilegedStatus = { graph.privilegedStatus },
                setHomeAsBack = { graph.setHomeAsBackEnabled(it) },
                setSelectR1Home = { graph.setSelectR1HomeEnabled(it) },
                setVirtualMouse = { graph.setVirtualMouseEnabled(it) },
                setSelectL1Back = { graph.setSelectL1BackEnabled(it) },
                setDockController = { graph.setDockController(it) },
                setManualInternalController = { guid, id -> graph.setManualInternalController(guid, id) },
                setSetupCompleted = { graph.settingsRepository.setSetupCompleted(it) },
                resetProduct = { graph.resetProduct() },
            )
    }
}

// [graph] is the same one the supervisor uses: they have to agree about whether a dock is present.
class MirrorViewModel(
    private val appContext: Context,
    private val graph: InputMirrorGraph,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val deps: MirrorDependencies = MirrorDependencies.from(graph),
) : ViewModel() {
    private val placeholders =
        ControllerPlaceholders(
            playerOne = appContext.getString(R.string.help_settings_controller_1),
            waitingExternal = appContext.getString(R.string.mirror_waiting_for_external_controller),
        )
    private val _state = MutableStateFlow(MirrorUiState())
    val state: StateFlow<MirrorUiState> = _state.asStateFlow()
    private val optionWrites = Mutex()

    /** The user's names for controllers; a change shows here at once. */
    val padNames: PadNames = graph.padNames

    // What [applyStatus] last showed, to show again when a controller is renamed or its battery is read.
    private var reading: Pair<MirrorStatus, List<ControllerDevice>>? = null

    private val presses = SetupPressSource(graph.processRepository)

    /** Whether the handheld has M1 and M2, for the mapping screen. */
    val hasRearKeys: Boolean = graph.hasRearKeys

    private val setupReads = SetupReads(graph.inputDeviceRepository::readNodeLayout, graph::readPad)

    private val undocked =
        UndockedSetup(presses, graph.inputDeviceRepository) { key, node, player ->
            graph.playing(key, player, setupReads.of(key, node, player))
        }

    // Docked play and the app's own buttons both follow the new layout at once.
    private val layoutSaved: () -> Unit = {
        MirrorStateStore.wake()
        faceKeys.reload()
    }

    val mappingWizard =
        MappingWizardController(
            profiles = graph.profileRepository,
            devices = graph.inputDeviceRepository,
            process = presses,
            settings = graph.settingsRepository,
            runtime = graph.runtimeRepository,
            scope = viewModelScope,
            onSaved = layoutSaved,
        )

    val remapEditor =
        RemapController(
            profiles = graph.profileRepository,
            devices = graph.inputDeviceRepository,
            settings = graph.settingsRepository,
            scope = viewModelScope,
            onSaved = layoutSaved,
            onSaveRefused = { controllerTest.say(appContext.getString(R.string.mirror_not_saved_newer_version)) },
        )

    val controllerTest: ControllerTestController =
        ControllerTestController(
            devices = graph.inputDeviceRepository,
            process = presses,
            scope = viewModelScope,
            meaningFor = { key, sourcePath, player -> setupReads.of(key, sourcePath, player).meaning },
        )

    val padLayout = PadLayoutController(graph.padLayouts, viewModelScope, io)

    val faceKeys = PadFaceKeysLoader(graph, viewModelScope, io)

    val rawNav = RawNavigator(graph.processRepository, RawNavGate.shared, viewModelScope, io)

    /**
     * The setup screen can be moved around (not testing, no capture step listening): it is driven
     * from the controller's raw stream, so a remap being edited never changes how it navigates.
     */
    val navigation: SetupNavigation =
        SetupNavigation(
            rawNav,
            canMonitor = { !mappingWizard.state.value.listening },
            onUndocked = undocked::navigable,
        ) {
            controllerSetup.target?.takeIf { !it.undocked }?.let { target ->
                NavSession(target.player, playsAs = { playsAs(target.player, graph) }) {
                    controllerSetup.awaitTestStopped()
                    val source = if (target.player > 1) target.source else graph.runtimeRepository.getRuntime().source
                    source?.let { setupReads.of(target.key, it, target.player).meaning }
                }
            }
        }

    private val controllerSetup =
        ControllerSetupController(
            appContext = appContext,
            graph = graph,
            io = io,
            scope = viewModelScope,
            state = _state,
            undocked = undocked,
            mappingWizard = mappingWizard,
            remapEditor = remapEditor,
            controllerTest = controllerTest,
            padLayout = padLayout,
            navigation = navigation,
            reads = setupReads,
        )

    fun openControllerSetup(player: Int = 1) = controllerSetup.open(player)

    fun closeControllerSetup() = controllerSetup.close()

    fun mapControls() = controllerSetup.mapControls()

    fun setTesting(on: Boolean) = controllerSetup.setTesting(on)

    fun setSetupShown(showing: Boolean) = controllerSetup.setShown(showing)

    fun mappingSaved() = controllerSetup.mappingSaved()

    fun cancelMapping() = controllerSetup.cancelMapping()

    fun resetToDefault() = controllerSetup.resetToDefault()

    init {
        // Process-wide, so a session an earlier activity left open would keep swallowing that pad.
        undocked.close()
        viewModelScope.launch {
            MirrorStateStore.problem.collect { problem -> _state.update { it.copy(problem = problem) } }
        }
        viewModelScope.launch {
            // Both are shown with the last reading, which may be one that could not be shown.
            merge(graph.padNames.changes(), MirrorStateStore.batteries).collect {
                runCatching { reading?.let { (status, devices) -> applyStatus(status, devices) } }
                    .onFailure { AppLog.w(TAG, "Could not show the latest names and batteries", it) }
            }
        }
        viewModelScope.launch {
            val completed =
                withContext(io) { runCatching { graph.settingsRepository.getSettings().setupCompleted } }
            completed.onFailure { AppLog.w(TAG, "Could not read setup completion", it) }
            _state.update { it.copy(setupCompleted = completed.getOrDefault(false)) }
        }
        viewModelScope.launch {
            // Off the main thread: establishing this costs a binder transact the first time, and on
            // a device that publishes PServerBinder without answering it that transact hangs until it
            // fails.
            var service = withContext(io) { deps.privilegedStatus() }
            // A service that is restarting answers later, so the dialog is not the last word.
            while (service != PrivilegedServiceStatus.Available) {
                _state.update { it.copy(loading = false, unsupported = true, serviceStatus = service) }
                delay(SERVICE_RECHECK_MS)
                service = withContext(io) { deps.privilegedStatus() }
            }
            _state.update {
                it.copy(
                    serviceStatus = service,
                    unsupported = false,
                    loading = MirrorStateStore.snapshot.value == null,
                )
            }

            withContext(io) { appContext.startSupervisor(TAG) }
            // Cold start: the supervisor may not have published a snapshot yet, so read once
            // directly to fill the screen immediately. Then observe the shared snapshot the
            // supervisor keeps fresh.
            if (MirrorStateStore.snapshot.value == null) {
                initialLoad()
            }
            MirrorStateStore.snapshot.collect { snapshot ->
                if (snapshot != null) {
                    // A bad reading is logged and the screen keeps the last one.
                    runCatching { applyStatus(snapshot.status, snapshot.devices) }
                        .onFailure { AppLog.w(TAG, "Could not show the latest reading", it) }
                    _state.update { it.copy(loading = false) }
                }
            }
        }
    }

    override fun onCleared() {
        undocked.close()
    }

    // The supervisor's next tick reads the controllers and publishes them, so a read here would only
    // repeat that slow one. It is made when no tick comes.
    fun onResume() {
        val seen = MirrorStateStore.published.value
        MirrorStateStore.wakeUnlessJustShown()
        viewModelScope.launch {
            withTimeoutOrNull(TICK_WAIT_MS) { MirrorStateStore.published.first { it != seen } } ?: refresh()
        }
    }

    private suspend fun initialLoad() {
        try {
            val (devices, status) = readDevicesAndStatus()
            applyStatus(status, devices)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _state.update {
                it.copy(
                    message = failed(appContext.getString(R.string.mirror_could_not_read_the_controllers), error),
                )
            }
        } finally {
            _state.update { it.copy(loading = false) }
        }
    }

    private suspend fun refresh() {
        try {
            val published = MirrorStateStore.snapshot.value
            val (devices, status) = readDevicesAndStatus()
            // A snapshot published during the read is newer than the read, and the collector shows it.
            if (MirrorStateStore.snapshot.value === published) applyStatus(status, devices)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // Transient root/device failures are expected during reconnects; keep last state.
        }
    }

    // Only the supervisor knows the pad mode. Its view is taken from the snapshot after the
    // privileged reads, so a publish that landed during them wins.
    private suspend fun readDevicesAndStatus(): Pair<List<ControllerDevice>, MirrorStatus> {
        val (devices, status) =
            withContext(io) { graph.getConnectedDevices() to graph.getMirrorStatus() }
        return devices to
            status.copy(
                supervisor =
                    MirrorStateStore.snapshot.value
                        ?.status
                        ?.supervisor,
            )
    }

    /** The snackbar showed [message]. */
    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    /** The snackbar showed [MirrorUiState.setupSaveError]. */
    fun setupSaveErrorShown() {
        _state.update { it.copy(setupSaveError = null) }
    }

    /** Setup's finish step already stored completion (with the master switch); show it here. */
    fun setupFinished() {
        _state.update { it.copy(setupCompleted = true, setupSaveError = null) }
    }

    /** The setup wizard was skipped; [onSaved] runs once that is stored. */
    fun markSetupDone(onSaved: () -> Unit) {
        viewModelScope.launch {
            val saved = withContext(io) { runCatching { deps.setSetupCompleted(true) } }
            saved.onFailure { AppLog.w(TAG, "Could not save setup completion", it) }
            if (saved.isSuccess) {
                _state.update { it.copy(setupCompleted = true, setupSaveError = null) }
                onSaved()
            } else {
                _state.update {
                    it.copy(
                        setupSaveError = appContext.getString(R.string.setup_wizard_could_not_save_try_again),
                    )
                }
            }
        }
    }

    internal fun applyStatus(
        status: MirrorStatus,
        available: List<ControllerDevice>,
    ) {
        reading = status to available
        val names = graph.padNames.all()
        val (localDevice, externalDevice) = displayedControllers(status, available, placeholders, names)

        _state.update {
            val setupPads = if (it.setupShown) graph.setupPadsNow(available, externalDevice) else it.setupPads
            it.copy(
                devices = available,
                localDevice = localDevice,
                externalDevice = externalDevice,
                dockPads =
                    dockPlayers(
                        status.controllerSlotIds,
                        available,
                        externalDevice,
                        status.extraPads,
                        names,
                        MirrorStateStore.batteries.value,
                    ),
                padLabels = padLabels(available.mapNotNull { pad -> pad.stableId?.let { it to pad.name } }, names),
                setupPads = setupPads,
                // The title falls back to this once the controller drops out of the list.
                setupName = setupPads.shownName(it.setupChosenPlayer, it.setupName),
                enabled = status.running,
                homeAsBack = status.homeAsBack,
                selectR1Home = status.selectR1Home,
                virtualMouse = status.virtualMouse,
                selectL1Back = status.selectL1Back,
                dockController = status.dockController,
                restartWaiting = status.expectedRunning && !status.running,
                docked = status.docked,
                manualInternalGuid = status.manualInternalGuid,
                manualInternalId = status.manualInternalId,
                daemonIncompatible = status.supervisor?.daemonIncompatible == true,
                startFailed = status.supervisor?.startFailed == true,
                playersTwoToFourOnly = status.running && status.source.isNullOrEmpty(),
                forwardedPaths = status.forwardedSources,
                // Before the supervisor's first publish there is no pad mode; keep the last one.
                padMode = status.supervisor?.padMode ?: it.padMode,
                inDockSession = status.supervisor?.inDockSession ?: it.inDockSession,
                // Null is a real answer: the switch was undone or the dock session ended.
                sessionChoice = if (status.supervisor != null) status.supervisor?.sessionChoice else it.sessionChoice,
                masterEnabled = status.masterEnabled,
                settingsTooNew = status.settingsTooNew,
            )
        }
        // Only Player 1 being forwarded takes the pad away from a setup screen reading it directly.
        controllerSetup.onDockStatus(status.docked, status.running && !status.source.isNullOrEmpty())
        controllerSetup.onControllers(available, status.running)
    }

    /**
     * The way out of settings a newer version wrote: the same reset Settings offers, which puts the
     * system back to stock first and only then clears the settings, now stamped with this schema.
     */
    fun resetTooNewSettings() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, settingsResetError = null) }
        viewModelScope.launch {
            try {
                when (val result = withContext(io) { deps.resetProduct() }) {
                    is PrivilegedResult.Ok -> {
                        _state.update {
                            it.copy(
                                settingsTooNew = false,
                                message =
                                    appContext.getString(R.string.mirror_settings_were_reset_for_this),
                            )
                        }
                        layoutSaved()
                        refresh()
                    }
                    is PrivilegedResult.Failed -> {
                        AppLog.w(TAG, "Could not reset settings written by a newer version: ${result.error}")
                        _state.update { it.copy(settingsResetError = result.error.userMessage(appContext)) }
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        settingsResetError =
                            failed(appContext.getString(R.string.mirror_could_not_reset_the_settings), error),
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    // Option toggles only persist the setting and advance its config generation. The supervisor
    // pushes the new options to the running daemon over the control fifo and waits for the daemon to
    // echo that generation; it restarts the daemon only if the echo never comes (LiveSettingsWatch).
    fun toggleHomeAsBack(nextValue: Boolean) =
        toggle("Home as Back $nextValue", { copy(homeAsBack = nextValue) }, { copy(homeAsBack = !nextValue) }) {
            deps.setHomeAsBack(nextValue)
        }

    fun toggleSelectL1Back(nextValue: Boolean) =
        toggle("Select+L1 Back $nextValue", { copy(selectL1Back = nextValue) }, { copy(selectL1Back = !nextValue) }) {
            deps.setSelectL1Back(nextValue)
        }

    fun toggleSelectR1Home(nextValue: Boolean) =
        toggle(
            "Select+R1 home $nextValue",
            { copy(selectR1Home = nextValue) },
            { copy(selectR1Home = !nextValue) },
        ) { deps.setSelectR1Home(nextValue) }

    // Show the switch at once, then store it. Writes queue, so the last tap is the one stored.
    private fun toggle(
        log: String,
        show: MirrorUiState.() -> MirrorUiState,
        revert: MirrorUiState.() -> MirrorUiState,
        write: () -> Unit,
    ) {
        if (_state.value.busy) return
        _state.update { it.show() }
        viewModelScope.launch {
            try {
                optionWrites.withLock {
                    withContext(io) {
                        AppLog.i(TAG, "User: $log")
                        write()
                    }
                }
                MirrorStateStore.wake()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.revert().copy(
                        message =
                            failed(
                                appContext.getString(R.string.settings_result_could_not_save_that_setting),
                                error,
                            ),
                    )
                }
            }
        }
    }

    /** What plays while docked, from the next dock on (and this one, unless switched for it). */
    fun setDockController(choice: DockController) {
        val previous = _state.value
        if (previous.busy || previous.dockController == choice) return
        _state.update { it.copy(busy = true, dockController = choice) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: when docked, play with $choice")
                    deps.setDockController(choice)
                }
                appContext.wakeSupervisor(TAG)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        dockController = previous.dockController,
                        message =
                            failed(
                                appContext.getString(R.string.settings_result_could_not_save_that_setting),
                                error,
                            ),
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun selectInternalController(device: ControllerDevice?) {
        if (_state.value.busy) return
        val guid = device?.guid?.takeIf { it.isNotEmpty() }
        val id = device?.stableId?.takeIf { it.isNotBlank() }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: internal controller ${guid ?: "automatic"}")
                    deps.setManualInternalController(guid, id)
                }
                MirrorStateStore.wake()
                _state.update { it.copy(manualInternalGuid = guid, manualInternalId = id) }
                refresh()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        message =
                            failed(
                                appContext.getString(R.string.settings_result_could_not_save_that_setting),
                                error,
                            ),
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun toggleVirtualMouse(nextValue: Boolean) =
        toggle("virtual mouse $nextValue", { copy(virtualMouse = nextValue) }, { copy(virtualMouse = !nextValue) }) {
            deps.setVirtualMouse(nextValue)
        }

    // The user sees [message]; the exception goes to the log only.
    private fun failed(
        message: String,
        error: Exception,
    ): String {
        AppLog.w(TAG, message, error)
        return message
    }

    companion object {
        private const val TAG = "MirrorUi"
        private const val SERVICE_RECHECK_MS = 5_000L

        /** Longer than a tick that reads the controllers takes. */
        private const val TICK_WAIT_MS = 3_000L

        val factory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY])
                    MirrorViewModel(app, app.appGraph)
                }
            }
    }
}

/** Names shown for a pad the screen knows about but cannot see right now. */
internal data class ControllerPlaceholders(
    val playerOne: String,
    val waitingExternal: String,
)

/**
 * Which pads the mirror screen should name for [status].
 *
 * The live external pick is the one the supervisor makes: [heldPlayerOne], else [selectPlayerOne]. When that returns nothing, a saved source is
 * matched on stable id, then guid. The event path is not an identity: the kernel reuses it, and a
 * pad that now owns the old number must not be labeled as the saved controller. The built-in pad is
 * only the one listed now: a saved target would hide that none is, and there is no Player 1
 * without it.
 */
internal fun displayedControllers(
    status: MirrorStatus,
    available: List<ControllerDevice>,
    placeholders: ControllerPlaceholders,
    ownNames: Map<String, String> = emptyMap(),
): Pair<ControllerDevice?, ControllerDevice?> {
    val autoLocal = available.firstOrNull { it.isInternal }
    val autoExternal =
        autoLocal?.let { local ->
            status.heldPlayerOne?.let {
                available.heldPlayerOne(
                    it,
                    status.controllerSlotIds,
                    status.favoriteExternalId,
                    status.manualExternalGuid,
                )
            } ?: available.selectPlayerOne(
                local,
                status.controllerSlotIds,
                status.manualExternalGuid,
                status.manualExternalName,
                status.favoriteExternalId,
                status.manualExternalId,
            )
        }
    val savedExternalIsLocal =
        autoLocal != null && savedIdentityMatches(status.source, status.sourceGuid, autoLocal)
    val externalDevice =
        autoExternal
            ?: if (ControllerSlots.playerOneId(status.controllerSlotIds) != null) {
                val id = ControllerSlots.playerOneId(status.controllerSlotIds)
                ControllerDevice(
                    // Away, so nothing matches it by name and the one shown can stand in.
                    name = ownNames.nameOf(id) ?: status.favoriteExternalName ?: placeholders.playerOne,
                    path = "",
                    guid = "",
                    controllerNumber = 0,
                    stableId = id,
                )
            } else if (savedExternalIsLocal ||
                (status.manualExternalGuid != null && !ControllerSlots.isConfigured(status.controllerSlotIds))
            ) {
                // With a manual pick that is absent, the last-mirrored identity may be the very
                // device the user picked away from; showing it would claim it is still the source.
                null
            } else {
                deviceFromSavedIdentity(
                    status.source,
                    status.sourceGuid,
                    available,
                    placeholders.waitingExternal,
                    stableId = status.manualExternalId,
                )
            }
    return autoLocal to externalDevice
}

// The guid decides when one was saved: event numbers are reused, so a path alone does not name a pad.
private fun savedIdentityMatches(
    path: String?,
    guid: String?,
    device: ControllerDevice,
): Boolean = if (!guid.isNullOrBlank()) device.guid == guid else path != null && device.path == path

private fun deviceFromSavedIdentity(
    path: String?,
    guid: String?,
    devices: List<ControllerDevice>,
    fallbackName: String,
    stableId: String?,
): ControllerDevice? {
    if (!stableId.isNullOrBlank()) {
        devices.find { it.isFavorite(stableId) }?.let { return it }
    }
    if (!guid.isNullOrBlank()) {
        devices.find { it.guid == guid }?.let { return it }
    }
    if (path.isNullOrEmpty() && guid.isNullOrEmpty() && stableId.isNullOrEmpty()) return null
    return ControllerDevice(
        name = fallbackName,
        path = "",
        guid = guid.orEmpty(),
        controllerNumber = 0,
        stableId = stableId,
    )
}
