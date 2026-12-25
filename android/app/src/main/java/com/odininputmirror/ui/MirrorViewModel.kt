package com.odininputmirror.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.selectPlayerOne
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.acceptsProfiles
import com.odininputmirror.domain.profile.isCustomized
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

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
    val comboHoldKillApp: Boolean = false,
    val dockController: DockController = DockController.External,
    val restartWaiting: Boolean = false,
    val docked: Boolean = false,
    val manualInternalGuid: String? = null,
    val manualExternalGuid: String? = null,
    val manualExternalName: String? = null,
    val manualExternalId: String? = null,
    val favoriteExternalId: String? = null,
    val favoriteExternalName: String? = null,
    val unsupported: Boolean = false,
    // The user made something for the external pad: a profile of their own or a remap.
    val hasCustomizations: Boolean = false,
    // Where the external pad's profile came from, as the last push resolved it; null before one.
    val profileSource: ProfileSource? = null,
    // The controller the setup screen is open for: 1, or a Dock Pad's player number.
    val setupPlayer: Int = 1,
    // Where that Dock Pad's profile came from; Player 1 uses [profileSource].
    val setupProfileSource: ProfileSource? = null,
    // The setup screen reads its pad through Android, with no mirror running.
    val setupUndocked: Boolean = false,
    // The setup screen is up from the moment it is asked for, reading the controller until it is ready.
    val setupShown: Boolean = false,
    // The controller's name, known before it is read, so the setup screen's title never waits.
    val setupName: String = "",
    // Old-editor bindings the upgrade could not carry over; cleared once the user maps or remaps.
    val migrationLost: Int = 0,
    // The service is published but never answers (Odin 2 Mini). Distinct from absent, because
    // telling that owner their device "doesn't have it" would be flatly wrong.
    // Why [unsupported] is true.
    val serviceStatus: PrivilegedServiceStatus? = null,
    val virtualMouse: Boolean = false,
    val padMode: PadMode? = null,
    // Docked with the app on; the per-dock switch only exists then.
    val inDockSession: Boolean = false,
    // This dock plays with this instead of [dockController]; cleared when the dock ends.
    val sessionChoice: DockController? = null,
    val masterEnabled: Boolean = true,
    // Settings stamped with a newer schema than this build knows: nothing privileged runs until reset.
    val settingsTooNew: Boolean = false,
    // The running daemon does not speak this build's protocol, and a relaunch did not fix it.
    val daemonIncompatible: Boolean = false,
    // The daemon runs Players 2–4 only, because Controller 1 is not connected.
    val playersTwoToFourOnly: Boolean = false,
    // Null until read: the first-run wizard opens only once this says setup never finished.
    val setupCompleted: Boolean? = null,
    val setupSaveError: String? = null,
) {
    // On a recognised handheld (e.g. Odin) the native layer flags the internal controller by
    // hardware signature and locks it. Otherwise the internal defaults to the first detected
    // controller and the user can re-pick it manually.
    val hasKnownInternalProfile: Boolean
        get() = devices.any { it.isKnownInternal }
}

// [graph] is the same one the supervisor uses: they have to agree about whether a dock is present.
class MirrorViewModel(
    private val appContext: Context,
    private val graph: InputMirrorGraph,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val placeholders =
        ControllerPlaceholders(
            savedBuiltIn = appContext.getString(R.string.mirror_saved_built_in_controller),
            playerOne = appContext.getString(R.string.help_settings_controller_1),
            waitingExternal = appContext.getString(R.string.mirror_waiting_for_external_controller),
        )
    private val _state = MutableStateFlow(MirrorUiState())
    val state: StateFlow<MirrorUiState> = _state.asStateFlow()

    // Where the setup screen hears the controller: the daemon docked, Android undocked.
    private val presses = SetupPressSource(graph.processRepository)

    private val undocked =
        UndockedSetup(presses, graph.inputDeviceRepository) { key, node, player ->
            graph.meaningFor(key, node, player, withRemaps = true)
        }

    // Owned rather than injected as second ViewModels: they live and die with this screen, and
    // borrowing this scope is what keeps their polling tied to the same lifecycle.
    val mappingWizard =
        MappingWizardController(
            profiles = graph.profileRepository,
            devices = graph.inputDeviceRepository,
            process = presses,
            settings = graph.settingsRepository,
            runtime = graph.runtimeRepository,
            scope = viewModelScope,
            // The card's badge is read straight back out of storage once the profile is written.
            onSaved = ::refreshMappingBadges,
        )

    val remapEditor =
        RemapController(
            profiles = graph.profileRepository,
            devices = graph.inputDeviceRepository,
            settings = graph.settingsRepository,
            scope = viewModelScope,
            onSaved = ::refreshMappingBadges,
        )

    val controllerTest =
        ControllerTestController(
            devices = graph.inputDeviceRepository,
            process = presses,
            scope = viewModelScope,
        )

    val padLayout = PadLayoutController(graph.padLayouts, viewModelScope, io)

    val rawNav = RawNavigator(graph.processRepository, RawNavGate.shared, viewModelScope, io)

    /**
     * The setup screen can be moved around (not testing, no capture step listening): it is driven
     * from the controller's raw stream, so a remap being edited never changes how it navigates.
     */
    val navigation =
        SetupNavigation(
            rawNav,
            canMonitor = { !mappingWizard.state.value.listening },
            onUndocked = undocked::navigable,
        ) {
            setupTarget?.takeIf { !it.undocked }?.let { target ->
                NavSession(target.player) {
                    val source = if (target.player > 1) target.source else graph.runtimeRepository.getRuntime().source
                    source?.let { graph.meaningFor(target.key, it, target.player) }
                }
            }
        }

    // What the setup screen is open for: its player, its pad's mapping key, and the node read for it
    // when that is not the running mirror's (a Dock Pad's source, or Player 1's pad undocked).
    private data class SetupTarget(
        val player: Int,
        val name: String,
        val key: MappingKey,
        val source: String?,
        // No mirror running: the pad is read through Android, and the handheld's controls navigate.
        val undocked: Boolean = false,
    )

    private var setupTarget: SetupTarget? = null

    /**
     * Open the controller setup for [player]: the pad live, its remaps, and mapping, all on one
     * screen. Remaps are written as they are made, so the live view shows each change straight away.
     */
    fun openControllerSetup(player: Int = 1) {
        if (setupOpening?.isActive == true || _state.value.setupShown) return
        _state.update {
            it.copy(setupShown = true, setupName = if (player <= 1) it.externalDevice?.name.orEmpty() else "")
        }
        setupOpening =
            viewModelScope.launch {
                val started = System.nanoTime()

                fun elapsed() = (System.nanoTime() - started) / NANOS_PER_MS
                val refuseSetup = { message: Int ->
                    _state.update { it.copy(setupShown = false, message = appContext.getString(message)) }
                }
                val target = withContext(io) { setupTargetFor(player) }
                val found = elapsed()
                if (target == null) {
                    refuseSetup(R.string.mirror_turn_this_controller_on)
                    return@launch
                }
                _state.update { it.copy(setupName = target.name) }
                val reading =
                    try {
                        !target.undocked ||
                            withContext(io) { undocked.open(target.key, checkNotNull(target.source), player) }
                    } catch (cancelled: CancellationException) {
                        // Closed while the pad was being opened: never leave it swallowed by a screen that is gone.
                        undocked.close()
                        throw cancelled
                    }
                if (!reading) {
                    refuseSetup(R.string.mirror_set_this_controller_up_docked)
                    return@launch
                }
                val read = elapsed()
                setupTarget = target
                _state.update {
                    it.copy(
                        setupPlayer = player,
                        setupProfileSource = null,
                        setupUndocked = target.undocked,
                    )
                }
                padLayout.open(target.key.value)
                controllerTest.open(target.name, player = player, probe = !target.undocked)
                remapEditor.open(target.name, target.key, player)
                if (player > 1) refreshMappingBadges()
                controllerTest.state.first { it.open }
                AppLog.i(
                    TAG,
                    "Setup for player $player ready in ${elapsed()} ms: found ${found}ms, read ${read - found}ms",
                )
            }
    }

    private var setupOpening: Job? = null

    private val layouts = LayoutPrefetch(graph.inputDeviceRepository, viewModelScope, io)

    private fun setupTargetFor(player: Int): SetupTarget? {
        if (player <= 1) {
            val device = _state.value.externalDevice ?: return null
            val key = device.mappingKey ?: return null
            val mirrored = graph.processRepository.isRunning() && graph.runtimeRepository.getRuntime().source != null
            return if (mirrored) {
                SetupTarget(
                    1,
                    device.name,
                    key,
                    null,
                )
            } else {
                SetupTarget(1, device.name, key, device.path, undocked = true)
            }
        }
        // The extras the last mirror started stay saved after it stops, so they only count while it runs.
        val running = graph.processRepository.isRunning()
        val extra =
            graph.runtimeRepository
                .getRuntime()
                .startedExtraPads
                .firstOrNull { it.slot == player }
                ?.takeIf { running }
        if (extra != null) {
            val device = _state.value.devices.firstOrNull { it.path == extra.source }
            if (device == null) AppLog.w(TAG, "Setup for player $player: forwarded pad ${extra.source} is not listed")
            return SetupTarget(player, device?.name ?: return null, device.mappingKey ?: return null, extra.source)
        }
        val id =
            ControllerSlots
                .normalize(graph.settingsRepository.getSettings().controllerSlotIds)
                .getOrNull(player - 1)
                ?.takeIf { it.isNotBlank() } ?: return null
        val device = _state.value.devices.firstOrNull { it.stableId == id }
        val key = device?.mappingKey
        if (key == null) {
            AppLog.w(TAG, "Setup for player $player: no listed pad with a mapping key for its slot")
            return null
        }
        // Docked with no Dock Pad for it: the screen still edits the pad's remaps, which are keyed by
        // the pad, not the slot; nothing lights and Press to Map stays off until it is forwarding. With no
        // mirror at all, the pad is read through Android instead.
        return if (running) {
            SetupTarget(player, device.name, key, null)
        } else {
            SetupTarget(player, device.name, key, device.path, undocked = true)
        }
    }

    fun closeControllerSetup() {
        setupOpening?.cancel()
        setupOpening = null
        navigation.close()
        viewModelScope.launch {
            if (mappingWizard.state.value.open) mappingWizard.cancelAndWait()
            controllerTest.close()
            remapEditor.close()
            setupTarget = null
            undocked.close()
            padLayout.close()
            _state.update {
                it.copy(
                    setupPlayer = 1,
                    setupProfileSource = null,
                    setupUndocked = false,
                    setupShown = false,
                    setupName = "",
                )
            }
        }
    }

    /**
     * Map every control on the setup screen. Prefilled with the profile in force (the user's or the
     * database's), so skipping keeps what already works.
     */
    fun mapControls() {
        val target = setupTarget ?: return
        val key = target.key
        if (mappingWizard.state.value.open) return
        // Up at once, saying it is reading, so a press of Press to Map never looks like it did nothing.
        mappingWizard.opening(target.name)
        // What the pad's buttons are as it plays now, for the L1 and R1 holds; read alongside the rest,
        // since nothing needs it until the first hold.
        val meaning = AtomicReference<ControllerMeaning?>()
        viewModelScope.launch(io) {
            val source = target.source ?: graph.runtimeRepository.getRuntime().source
            meaning.set(source?.let { graph.meaningFor(key, it, target.player) })
        }
        viewModelScope.launch {
            val started = System.nanoTime()
            val current =
                withContext(io) {
                    // Only the supervisor's pushes record what is in force; right after the app starts
                    // there may not have been one yet. Resolve now rather than guess, because guessing
                    // "a profile applies" on a pad the console translates would save one that never does.
                    if (target.player > 1 && target.source != null) {
                        graph.dockPadBindingsFor(key, target.source)
                        graph.currentProfile(key)
                    } else {
                        graph.currentProfile(key)
                            ?: (target.source ?: graph.runtimeRepository.getRuntime().source)?.let { source ->
                                graph.bindingsFor(key, source)
                                graph.currentProfile(key)
                            }
                    }
                }
            // A pad the console already translates can't take a profile; what is pressed becomes
            // remaps instead, which is what the user meant by pressing it.
            val asRemaps = !acceptsProfiles(current?.source)
            val read = (System.nanoTime() - started) / NANOS_PER_MS
            // The daemon has one log: the live view's echo stops before a capture starts.
            controllerTest.pause()
            val stopped = (System.nanoTime() - started) / NANOS_PER_MS - read
            AppLog.i(TAG, "Press to Map for player ${target.player}: profile ${read}ms, stopping the test ${stopped}ms")
            // Closed while it was reading: nothing to open.
            if (!mappingWizard.state.value.loading) return@launch
            mappingWizard.open(
                target.name,
                key,
                startFrom = if (asRemaps) null else current?.mapping,
                asRemaps = asRemaps,
                player = target.player,
                sourcePath = target.source,
                roleOf = { code -> meaning.get()?.roleOfButton(code) },
            )
        }
    }

    /** Light presses as the console receives them (true), with nothing on screen moving, or stop. */
    fun setTesting(on: Boolean) {
        if (on) controllerTest.resume() else viewModelScope.launch { controllerTest.pause() }
    }

    /** The wizard wrote its profile: back to the live view, which now shows it. */
    fun mappingSaved() {
        val changed = mappingWizard.state.value.wizard.changed
        mappingWizard.close()
        remapEditor.reload()
        controllerTest.say(
            if (changed) {
                appContext.getString(R.string.mirror_saved_try_it_the_controller)
            } else {
                appContext.getString(R.string.mirror_nothing_was_pressed_so_nothing)
            },
        )
    }

    /**
     * Put this pad back exactly as the console first detected it: drop the user's own profiles
     * and every remap, handing it back to the database or the firmware.
     */
    fun resetToDefault() {
        val key = setupTarget?.key ?: _state.value.externalDevice?.mappingKey ?: return
        viewModelScope.launch {
            withContext(io) {
                graph.profileRepository.clearUsers(key)
                graph.profileRepository.saveRemaps(key, Remaps())
                graph.settingsRepository.bumpConfigGeneration()
            }
            remapEditor.reload()
            controllerTest.say(appContext.getString(R.string.mirror_back_to_default_the_controller))
            refreshMappingBadges()
        }
    }

    init {
        viewModelScope.launch {
            val completed =
                withContext(io) { runCatching { graph.settingsRepository.getSettings().setupCompleted } }
            completed.onFailure { AppLog.w(TAG, "Could not read setup completion", it) }
            _state.update { it.copy(setupCompleted = completed.getOrDefault(true)) }
        }
        viewModelScope.launch {
            // Off the main thread: establishing this costs a binder transact the first time, and on
            // a device that publishes PServerBinder without answering it that transact hangs until it
            // fails.
            val service = withContext(io) { graph.privilegedStatus }
            if (service != PrivilegedServiceStatus.Available) {
                _state.update { it.copy(loading = false, unsupported = true, serviceStatus = service) }
                return@launch
            }
            _state.update { it.copy(serviceStatus = service) }

            withContext(io) { startSupervisor() }
            // Cold start: the supervisor may not have published a snapshot yet, so read once
            // directly to fill the screen immediately. Then observe the shared snapshot the
            // supervisor keeps fresh — the UI no longer runs its own PServer poll loop in
            // parallel with the service.
            if (MirrorStateStore.snapshot.value == null) {
                initialLoad()
            }
            MirrorStateStore.snapshot.collect { snapshot ->
                if (snapshot != null) {
                    applyStatus(snapshot.status, snapshot.devices)
                    _state.update { it.copy(loading = false) }
                }
            }
        }
    }

    // Pull a fresh reading immediately on resume so opening the app doesn't wait for the next
    // supervisor tick; steady-state updates arrive through the observed snapshot.
    fun onResume() {
        viewModelScope.launch { refresh() }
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
            val (devices, status) = readDevicesAndStatus()
            applyStatus(status, devices)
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
            val saved = withContext(io) { runCatching { graph.settingsRepository.setSetupCompleted(true) } }
            saved.onFailure { AppLog.w(TAG, "Could not save setup completion", it) }
            if (saved.isSuccess) {
                _state.update { it.copy(setupCompleted = true, setupSaveError = null) }
                onSaved()
            } else {
                _state.update {
                    it.copy(
                        setupSaveError = appContext.getString(R.string.mirror_could_not_save_setup_try),
                    )
                }
            }
        }
    }

    private suspend fun applyStatus(
        status: MirrorStatus,
        available: List<ControllerDevice>,
    ) {
        val (localDevice, externalDevice) = displayedControllers(status, available, placeholders)
        layouts.onControllers(available, status.manualInternalGuid)
        val mappingKey = externalDevice?.mappingKey
        val (hasCustomizations, profileSource, migrationLost) =
            withContext(io) {
                Triple(
                    mappingKey?.let(::hasCustomizationsFor) ?: false,
                    mappingKey?.let(graph::profileSource),
                    mappingKey?.let(graph.profileRepository::migrationLost) ?: 0,
                )
            }

        _state.update {
            it.copy(
                devices = available,
                localDevice = localDevice,
                externalDevice = externalDevice,
                enabled = status.running,
                homeAsBack = status.homeAsBack,
                comboHoldKillApp = status.comboHoldKillApp,
                virtualMouse = status.virtualMouse,
                dockController = status.dockController,
                restartWaiting = status.expectedRunning && !status.running,
                docked = status.docked,
                manualInternalGuid = status.manualInternalGuid,
                manualExternalGuid = status.manualExternalGuid,
                manualExternalName = status.manualExternalName,
                manualExternalId = status.manualExternalId,
                favoriteExternalId = status.favoriteExternalId,
                favoriteExternalName = status.favoriteExternalName,
                // Database profiles deliberately do not count: the green border and CUSTOM MAPPING
                // badge mean "the user made this", and a pad that merely matched its profile would
                // otherwise wear them out of the box.
                hasCustomizations = hasCustomizations,
                profileSource = profileSource,
                migrationLost = migrationLost,
                daemonIncompatible = status.supervisor?.daemonIncompatible == true,
                playersTwoToFourOnly = status.running && status.source.isNullOrEmpty(),
                // Before the supervisor's first publish there is no pad mode; keep the last one.
                padMode = status.supervisor?.padMode ?: it.padMode,
                inDockSession = status.supervisor?.inDockSession ?: it.inDockSession,
                sessionChoice =
                    status.supervisor.let { view ->
                        if (view !=
                            null
                        ) {
                            view.sessionChoice
                        } else {
                            it.sessionChoice
                        }
                    },
                masterEnabled = status.masterEnabled,
                settingsTooNew = status.settingsTooNew,
            )
        }
    }

    /**
     * The way out of settings a newer version wrote: the same reset Settings offers, which puts the
     * system back to stock first and only then clears the settings, now stamped with this schema.
     */
    fun resetTooNewSettings() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                when (val result = withContext(io) { graph.resetProduct() }) {
                    is PrivilegedResult.Ok -> {
                        _state.update {
                            it.copy(
                                settingsTooNew = false,
                                message =
                                    appContext.getString(R.string.mirror_settings_were_reset_for_this),
                            )
                        }
                        MirrorStateStore.wake()
                        refresh()
                    }
                    is PrivilegedResult.Failed -> {
                        AppLog.w(TAG, "Could not reset settings written by a newer version: ${result.error}")
                        _state.update { it.copy(message = result.error.userMessage(appContext)) }
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        message = failed(appContext.getString(R.string.mirror_could_not_reset_the_settings), error),
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun hasCustomizationsFor(key: MappingKey): Boolean =
        isCustomized(graph.profileSource(key), graph.profileRepository.remaps(key))

    /**
     * Recompute just the badge fields after the editor writes.
     *
     * Needed because the rest of this screen's state arrives on the supervisor's snapshot, and that
     * only re-emits when the mirror or the device list changes — neither of which a mapping edit
     * does. Without this the card keeps whatever badge it had when the last snapshot landed, so a
     * freshly seeded or freshly cleared pad shows the previous answer until something unrelated
     * happens to move the supervisor.
     */
    fun refreshMappingBadges() {
        setupTarget?.takeIf { it.player > 1 }?.let { target ->
            viewModelScope.launch {
                val source = withContext(io) { graph.profileSource(target.key) }
                _state.update { it.copy(setupProfileSource = source) }
            }
        }
        viewModelScope.launch {
            val key = _state.value.externalDevice?.mappingKey ?: return@launch
            val (custom, source, lost) =
                withContext(io) {
                    Triple(
                        hasCustomizationsFor(key),
                        graph.profileSource(key),
                        graph.profileRepository.migrationLost(key),
                    )
                }
            _state.update { it.copy(hasCustomizations = custom, profileSource = source, migrationLost = lost) }
        }
    }

    // Option toggles only persist the setting and advance its config generation. The supervisor
    // pushes the new options to the running daemon over the control fifo and waits for the daemon to
    // echo that generation; it restarts the daemon only if the echo never comes (LiveSettingsWatch).
    fun toggleHomeAsBack(nextValue: Boolean) {
        val current = _state.value
        if (current.busy) return
        _state.update { it.copy(homeAsBack = nextValue) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: Home as Back $nextValue")
                    graph.setHomeAsBackEnabled(nextValue)
                }
                MirrorStateStore.wake()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        homeAsBack = !nextValue,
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

    fun toggleComboHoldKillApp(nextValue: Boolean) {
        val current = _state.value
        if (current.busy) return
        _state.update { it.copy(comboHoldKillApp = nextValue) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: Select+Start closes app $nextValue")
                    graph.setComboHoldKillAppEnabled(nextValue)
                }
                MirrorStateStore.wake()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        comboHoldKillApp = !nextValue,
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
                    graph.setDockController(choice)
                }
                MirrorStateStore.wake()
                startSupervisor()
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

    fun selectInternalController(guid: String?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: internal controller ${guid ?: "automatic"}")
                    graph.setManualInternalController(guid)
                }
                MirrorStateStore.wake()
                _state.update { it.copy(manualInternalGuid = guid) }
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

    fun toggleVirtualMouse(nextValue: Boolean) {
        val current = _state.value
        if (current.busy) return
        _state.update { it.copy(virtualMouse = nextValue) }
        viewModelScope.launch {
            try {
                withContext(io) {
                    AppLog.i(TAG, "User: virtual mouse $nextValue")
                    graph.setVirtualMouseEnabled(nextValue)
                }
                MirrorStateStore.wake()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update {
                    it.copy(
                        virtualMouse = !nextValue,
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

    private fun startSupervisor() {
        appContext.startForegroundService(Intent(appContext, InputMirrorSupervisorService::class.java))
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
        private const val NANOS_PER_MS = 1_000_000L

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
    val savedBuiltIn: String,
    val playerOne: String,
    val waitingExternal: String,
)

/**
 * Which pads the mirror screen should name for [status].
 *
 * The live external pick is [selectPlayerOne]. When that returns nothing, a saved source is
 * matched on stable id, then guid. The event path is not an identity: the kernel reuses it, and a
 * pad that now owns the old number must not be labeled as the saved controller. The built-in target
 * may still match on path, because older saves have no guid.
 */
internal fun displayedControllers(
    status: MirrorStatus,
    available: List<ControllerDevice>,
    placeholders: ControllerPlaceholders,
): Pair<ControllerDevice?, ControllerDevice?> {
    val autoLocal = available.firstOrNull { it.isInternal }
    val autoExternal =
        available.selectPlayerOne(
            autoLocal,
            status.controllerSlotIds,
            status.manualExternalGuid,
            status.manualExternalName,
            status.favoriteExternalId,
            status.manualExternalId,
        )
    val savedExternalIsLocal =
        autoLocal != null && savedIdentityMatches(status.source, status.sourceGuid, autoLocal)
    val localDevice =
        autoLocal
            ?: deviceFromSavedIdentity(
                status.target,
                status.targetGuid,
                available,
                placeholders.savedBuiltIn,
                stableId = null,
                matchPath = true,
            )
    val externalDevice =
        autoExternal
            ?: if (ControllerSlots.playerOneId(status.controllerSlotIds) != null) {
                ControllerDevice(
                    name = status.favoriteExternalName ?: placeholders.playerOne,
                    path = "",
                    guid = "",
                    controllerNumber = 0,
                    stableId = ControllerSlots.playerOneId(status.controllerSlotIds),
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
                    matchPath = false,
                )
            }
    return localDevice to externalDevice
}

private fun savedIdentityMatches(
    path: String?,
    guid: String?,
    device: ControllerDevice,
): Boolean = (guid != null && device.guid == guid) || (path != null && device.path == path)

private fun deviceFromSavedIdentity(
    path: String?,
    guid: String?,
    devices: List<ControllerDevice>,
    fallbackName: String,
    stableId: String?,
    matchPath: Boolean,
): ControllerDevice? {
    if (!stableId.isNullOrBlank()) {
        devices.find { it.isFavorite(stableId) }?.let { return it }
    }
    if (!guid.isNullOrBlank()) {
        devices.find { it.guid == guid }?.let { return it }
    }
    // Event nodes are reused. Matching the saved path alone labels whichever pad now owns that
    // number. The built-in lookup still may, because that path is how a saved target is found
    // when the guid was never stored.
    if (matchPath && !path.isNullOrBlank()) {
        devices.find { it.path == path }?.let { return it }
    }
    if (path.isNullOrEmpty() && guid.isNullOrEmpty() && stableId.isNullOrEmpty()) return null
    return ControllerDevice(
        name = fallbackName,
        path = if (matchPath) path.orEmpty() else "",
        guid = guid.orEmpty(),
        controllerNumber = 0,
        stableId = stableId,
    )
}
