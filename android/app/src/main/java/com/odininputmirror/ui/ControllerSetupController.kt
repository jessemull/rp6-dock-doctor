package com.odininputmirror.ui

import android.content.Context
import com.odininputmirror.R
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadReading
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.ui.profile.ControllerTestController
import com.odininputmirror.ui.profile.KnownPad
import com.odininputmirror.ui.profile.MappingWizardController
import com.odininputmirror.ui.profile.PadLayoutController
import com.odininputmirror.ui.profile.RemapController
import com.odininputmirror.ui.profile.SetupNavigation
import com.odininputmirror.ui.profile.UndockedSetup
import com.odininputmirror.ui.profile.screenButtonRole
import com.odininputmirror.ui.profile.screenButtonTarget
import com.odininputmirror.ui.profile.shownName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opens controller setup, Press to Map, and the live test for one player.
 *
 * [MirrorViewModel] keeps the screen state; this owns the open session.
 */
internal class ControllerSetupController(
    private val appContext: Context,
    private val graph: InputMirrorGraph,
    private val io: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<MirrorUiState>,
    private val undocked: UndockedSetup,
    private val mappingWizard: MappingWizardController,
    private val remapEditor: RemapController,
    private val controllerTest: ControllerTestController,
    private val padLayout: PadLayoutController,
    private val navigation: SetupNavigation,
    private val reads: SetupReads,
) {
    var target: SetupTarget? = null
        private set

    private var replacing = false

    // The open setup's controller went away and has not been read again since.
    private var dropped = false
    private var switching: Job? = null
    private var opening: Job? = null
    private var mapping: Job? = null

    // The last read that was cancelled by a switch, which may still be on its way out.
    private var left: Job? = null
    private var openingPlayer = 0

    // The dock and forwarding as they were when the open setup was asked for.
    private var openedDocked = false
    private var openedRunning = false

    // The screen is on, and Test is running on it.
    private var shown = true
    private var testing = false

    // Test letting go of the daemon's monitor, which must land before anything monitors again.
    private var testStopping: Job? = null

    // Said once the setup now opening is up.
    private var notice: String? = null

    /**
     * Open the controller setup for [player]: the pad live, its remaps, and mapping, all on one
     * screen. Remaps are written as they are made, so the live view shows each change straight away.
     */
    fun open(player: Int = 1) {
        // Asked for again while it is still being read.
        if (opening?.isActive == true && !replacing && player == openingPlayer) return
        if (!replacing && state.value.setupShown) {
            if (player == state.value.setupPlayer && target != null) return
            opening?.let { left = it }
            val leaving = left
            leaving?.cancel()
            opening = null
            switching?.cancel()
            mapping?.cancel()
            navigation.close()
            state.update { it.copy(setupChosenPlayer = player) }
            // Nothing may act on the pad being left while the next one is read.
            target = null
            switching =
                scope.launch {
                    // It closes the pad it was reading on its way out, which must not be the next one.
                    leaving?.join()
                    if (mappingWizard.inUse) mappingWizard.cancelAndWait()
                    controllerTest.close()
                    remapEditor.close()
                    undocked.close()
                    replacing = true
                    open(player)
                }
            return
        }
        replacing = false
        if (opening?.isActive == true) return
        openingPlayer = player
        reads.forget()
        openedDocked = state.value.docked
        val pads = graph.setupPadsNow(state.value.devices, state.value.externalDevice)
        // Before the screen is up, so it never opens on another controller's drawing and then swaps.
        val model = pads.firstOrNull { it.player == player }?.model
        model?.let(padLayout::open)
        state.update {
            it.copy(
                setupShown = true,
                setupChosenPlayer = player,
                setupName = pads.shownName(player, if (player <= 1) it.externalDevice?.name.orEmpty() else ""),
                setupPads = pads,
                setupFaceLink = model?.let(padLayout::faces) ?: FaceLink.NONE,
            )
        }
        opening =
            scope.launch {
                val started = System.nanoTime()

                fun elapsed() = (System.nanoTime() - started) / NANOS_PER_MS
                val refuseSetup = { message: Int ->
                    state.update { it.copy(setupShown = false, message = appContext.getString(message)) }
                }
                val foundTarget =
                    withContext(io) {
                        openedRunning =
                            graph.processRepository.isRunning() &&
                            !graph.runtimeRepository
                                .getRuntime()
                                .source
                                .isNullOrEmpty()
                        setupTargetFor(player, graph, state.value.devices, state.value.externalDevice)
                    }
                val found = elapsed()
                if (foundTarget == null) {
                    refuseSetup(R.string.mirror_turn_this_controller_on)
                    return@launch
                }
                val name = shownName(foundTarget)
                state.update { it.copy(setupName = name) }
                val reading =
                    try {
                        !foundTarget.undocked ||
                            withContext(io) { openUndocked(foundTarget.key, checkNotNull(foundTarget.source), player) }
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
                target = foundTarget
                dropped = false
                AppLog.i(
                    TAG,
                    "Setup open player $player source=${foundTarget.source ?: "mirror"} undocked=${foundTarget.undocked}",
                )
                state.update {
                    it.copy(
                        setupPlayer = player,
                        setupUndocked = foundTarget.undocked,
                        setupDisconnected = false,
                    )
                }
                padLayout.open(foundTarget.key.model().value)
                val (path, pad) =
                    withContext(io) {
                        val path = mappingSourceFor(foundTarget, graph) ?: foundTarget.nodePath
                        path to reads.of(foundTarget.key, path, player).also { rememberFaces(foundTarget.key, it) }
                    }
                state.update { it.copy(setupFaceLink = pad.faceLink) }
                controllerTest.follow(pad.faceLink)
                controllerTest.open(
                    name,
                    player = player,
                    probe = !foundTarget.undocked,
                    key = foundTarget.key,
                    sourcePath = path,
                    axesRestAtZero = foundTarget.undocked,
                    // Docked with no Dock Pad for this player: the daemon would ignore a monitor for it.
                    unforwarded = player > 1 && !foundTarget.undocked && foundTarget.source == null,
                )
                remapEditor.open(name, foundTarget.key, player)
                state.update { it.copy(setupPads = graph.setupPadsNow(it.devices, it.externalDevice)) }
                controllerTest.state.first { it.open }
                notice?.let(controllerTest::say)
                notice = null
                AppLog.i(
                    TAG,
                    "Setup for player $player ready in ${elapsed()} ms: found ${found}ms, read ${read - found}ms",
                )
            }
    }

    /** What the screen calls [pad]: its name from the user, or a tag where two are called the same. */
    private fun shownName(pad: SetupTarget): String = state.value.setupPads.shownName(pad.player, pad.name)

    // Both ask about the same moment, so one read of the devices answers them.
    private fun openUndocked(
        key: MappingKey,
        node: String,
        player: Int,
    ): Boolean =
        graph.inputDeviceRepository.inOneRead {
            undocked.open(key, node, player).also { opened -> if (opened) reads.of(key, node, player) }
        }

    // So the next setup of this model opens with its face buttons already in their places.
    private fun rememberFaces(
        key: MappingKey,
        pad: PadReading,
    ) {
        if (pad.layout != null && pad.meaning != null) padLayout.rememberFaces(key.model().value, pad.faceLink)
    }

    /** Read [player]'s controller again from the start, even while an earlier read is under way. */
    private fun reopen(player: Int) {
        target = null
        opening?.cancel()
        open(player)
    }

    /**
     * Setup reads its pad one way docked and another undocked, chosen when it opens, so it closes
     * when that stops being true.
     */
    fun onDockStatus(
        docked: Boolean,
        running: Boolean,
    ) {
        val open = target ?: return
        val grabbed = open.undocked && running && !openedRunning
        if (docked == openedDocked && !grabbed) return
        AppLog.i(TAG, "Setup closed: docked=$docked forwarding=$running")
        close()
        state.update { it.copy(message = appContext.getString(R.string.mirror_dock_changed_setup_closed)) }
    }

    /**
     * Track whether the open setup's controller is still among [devices], and read it again when it
     * comes back, as its node may be new. [running] is whether the mirror is.
     */
    fun onControllers(
        devices: List<ControllerDevice>,
        running: Boolean,
    ) {
        val open = target ?: return
        // An empty list was not read: the built-in pad is otherwise always on it.
        if (devices.isEmpty()) return
        val connected = devices.any { it.mappingKey == open.key }
        state.update { it.copy(setupDisconnected = !connected) }
        if (!connected) {
            dropped = true
            reads.forget()
        }
        // Press to Map holds what was pressed, so it is left open. Docked, wait for the mirror.
        val ready = connected && dropped && !mappingWizard.state.value.open && (open.undocked || running)
        val stillPlayerOne = open.player > 1 || state.value.externalDevice?.mappingKey == open.key
        if (!ready || !stillPlayerOne) return
        reopen(open.player)
    }

    fun close() {
        target = null
        mapping?.cancel()
        reads.forget()
        opening?.cancel()
        opening = null
        switching?.cancel()
        switching = null
        replacing = false
        testing = false
        notice = null
        navigation.close()
        scope.launch {
            if (mappingWizard.inUse) mappingWizard.cancelAndWait()
            controllerTest.close()
            remapEditor.close()
            undocked.close()
            padLayout.close()
            state.update {
                it.copy(
                    setupPlayer = 1,
                    setupChosenPlayer = 1,
                    setupUndocked = false,
                    setupDisconnected = false,
                    setupShown = false,
                    setupName = "",
                    setupPads = emptyList(),
                    setupFaceLink = FaceLink.NONE,
                )
            }
        }
    }

    /**
     * Map every control on the setup screen. Prefilled with the profile in force (the user's or the
     * database's), so skipping keeps what already works.
     */
    fun mapControls() {
        val openTarget = target ?: return
        val key = openTarget.key
        if (mappingWizard.inUse || mapping?.isActive == true) return
        val source = mappingSourceFor(openTarget, graph)
        val ready = source?.let { reads.ready(key, it, openTarget.player) }
        // Already read, so mapping comes straight up and there is no wait to show.
        if (ready == null) mappingWizard.opening(shownName(openTarget))
        mapping =
            scope.launch {
                val started = System.nanoTime()
                val pad = ready ?: source?.let { withContext(io) { reads.of(key, it, openTarget.player) } }
                val meaning = pad?.meaning
                // What a push would use now. The last one may be from before a mapping just saved.
                val current = pad?.profile
                // Both screens edit the same remaps whenever a profile already makes the pad playable.
                // A pad with no usable profile still needs Press to Map to write one.
                val asRemaps = alreadyPlayable(current?.source)
                val read = (System.nanoTime() - started) / NANOS_PER_MS
                testStopping?.join()
                val stopped = (System.nanoTime() - started) / NANOS_PER_MS - read
                AppLog.i(
                    TAG,
                    "Press to Map for player ${openTarget.player}: source=${source ?: "none"} " +
                        "profile=${current?.source} asRemaps=$asRemaps meaning=${meaning != null} " +
                        "read ${read}ms, stopping the test ${stopped}ms",
                )
                // Closed while it was reading: nothing to open.
                if (target !== openTarget || (ready == null && !mappingWizard.state.value.loading)) return@launch
                // The steps show at once. No press is taken until the pad is known to be the one read, so
                // none is lost if it is not.
                val same = if (ready == null) null else async(io) { !reads.outOfDate(source, ready) }
                mappingWizard.open(
                    shownName(openTarget),
                    key,
                    // Prefill is display only: the walk still starts at the first control this session.
                    startFrom = current?.mapping,
                    asRemaps = asRemaps,
                    player = openTarget.player,
                    sourcePath = source,
                    faceLink = state.value.setupFaceLink,
                    roleOf = { code -> screenButtonRole(code, meaning, state.value.setupFaceLink) },
                    roleOfAxis = { code, sign -> meaning?.roleOfAxis(code, sign) },
                    roleTargetOf = { code -> screenButtonTarget(code, meaning, state.value.setupFaceLink) },
                    roleTargetOfAxis = { code, sign -> meaning?.roleTargetOfAxis(code, sign) },
                    known = KnownPad(pad?.layout) { same?.await() ?: true },
                )
                mappingWizard.state.first { it.open && !it.loading }
                AppLog.i(
                    TAG,
                    "Press to Map for player ${openTarget.player} ready in ${(System.nanoTime() - started) / NANOS_PER_MS} ms",
                )
                if (same?.await() == false) readChanged(openTarget)
            }
    }

    private fun alreadyPlayable(source: ProfileSource?): Boolean =
        source == ProfileSource.Firmware || source == ProfileSource.User || source is ProfileSource.Database

    /** The pad is not the one that was read, and a profile saved from that would never apply. */
    private fun readChanged(openTarget: SetupTarget) {
        val wizard = mappingWizard.state.value
        if (target !== openTarget || wizard.saving || wizard.saved) return
        AppLog.i(TAG, "Player ${openTarget.player}'s controller changed since it was read; reading it again")
        notice = appContext.getString(R.string.mirror_controller_changed_map_again)
        reopen(openTarget.player)
    }

    /** Light presses as the console receives them (true), with nothing on screen moving, or stop. */
    fun setTesting(on: Boolean) {
        testing = on
        if (on) startTest() else stopTest()
    }

    /**
     * The screen came up, or was closed or left for another app. Left, the daemon's monitor is ended: while
     * it runs, buttons mapped to Home and Back do nothing, in whatever is open.
     */
    fun setShown(showing: Boolean) {
        shown = showing
        mappingWizard.setShown(showing)
        if (!showing) navigation.close()
        if (testing) {
            if (showing) startTest() else stopTest()
        }
    }

    private fun startTest() {
        scope.launch {
            testStopping?.join()
            if (testing && shown) controllerTest.resume()
        }
    }

    private fun stopTest() {
        val before = testStopping
        testStopping =
            scope.launch {
                before?.join()
                controllerTest.pause()
            }
    }

    /** Returns once Test has let go of the daemon's monitor, for navigation to start its own. */
    suspend fun awaitTestStopped() {
        testStopping?.join()
    }

    /** The wizard wrote its profile: back to the live view, which now shows it. */
    fun mappingSaved() {
        mapping?.cancel()
        val changed = mappingWizard.state.value.wizard.changed
        val refused = mappingWizard.state.value.saveRefused
        // Read before closing. Changes to the buttons are not part of what was read from the pad.
        val newProfile = changed && !refused && !mappingWizard.asRemaps
        mappingWizard.close()
        if (newProfile) reads.forget()
        remapEditor.reload()
        navigation.refresh()
        controllerTest.say(
            appContext.getString(
                when {
                    refused -> R.string.mirror_not_saved_newer_version
                    changed -> R.string.mirror_saved_try_it_the_controller
                    else -> R.string.mirror_nothing_was_pressed_so_nothing
                },
            ),
        )
    }

    /** Leave Press to Map without saving. */
    fun cancelMapping() {
        // A save already under way finishes and closes mapping itself.
        if (mappingWizard.state.value.saving) return
        mapping?.cancel()
        mappingWizard.cancel()
    }

    /**
     * Put this pad back exactly as the console first detected it: drop the user's own profiles
     * and every remap, handing it back to the database or the firmware. Other pads of the same model
     * keep theirs.
     */
    fun resetToDefault() {
        // No fallback to Player 1's pad: while another player's setup is read there is nothing to reset.
        val key = target?.key ?: return
        // Now, so Press to Map does not start from the profile being deleted, and again below.
        reads.forget()
        scope.launch {
            val reset =
                withContext(io) {
                    // The emptied per-pad record also hides the model-wide one it would fall back to.
                    val cleared = graph.profileRepository.clearUsers(key)
                    val emptied = graph.profileRepository.saveRemaps(key, Remaps())
                    graph.forgetResolvedProfiles()
                    graph.settingsRepository.bumpConfigGeneration()
                    remapEditor.onSaved()
                    cleared && emptied
                }
            reads.forget()
            remapEditor.reload()
            navigation.refresh()
            controllerTest.say(
                appContext.getString(
                    if (reset) {
                        R.string.mirror_back_to_default_the_controller
                    } else {
                        R.string.mirror_not_saved_newer_version
                    },
                ),
            )
        }
    }

    private companion object {
        private const val TAG = "MirrorUi"
        private const val NANOS_PER_MS = 1_000_000L
    }
}
