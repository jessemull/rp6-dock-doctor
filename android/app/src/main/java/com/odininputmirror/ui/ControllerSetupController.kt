package com.odininputmirror.ui

import android.content.Context
import com.odininputmirror.R
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.ui.profile.ControllerTestController
import com.odininputmirror.ui.profile.MappingWizardController
import com.odininputmirror.ui.profile.PadLayoutController
import com.odininputmirror.ui.profile.RemapController
import com.odininputmirror.ui.profile.SetupNavigation
import com.odininputmirror.ui.profile.UndockedSetup
import com.odininputmirror.ui.profile.screenButtonRole
import com.odininputmirror.ui.profile.screenButtonTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
) {
    var target: SetupTarget? = null
        private set

    private var replacing = false
    private var switching: Job? = null
    private var opening: Job? = null

    /**
     * Open the controller setup for [player]: the pad live, its remaps, and mapping, all on one
     * screen. Remaps are written as they are made, so the live view shows each change straight away.
     */
    fun open(player: Int = 1) {
        if (opening?.isActive == true && !replacing) return
        if (!replacing && state.value.setupShown) {
            if (player == state.value.setupPlayer && target != null) return
            opening?.cancel()
            opening = null
            switching?.cancel()
            navigation.close()
            switching =
                scope.launch {
                    if (mappingWizard.state.value.open) mappingWizard.cancelAndWait()
                    controllerTest.close()
                    remapEditor.close()
                    target = null
                    undocked.close()
                    replacing = true
                    open(player)
                }
            return
        }
        replacing = false
        if (opening?.isActive == true) return
        state.update {
            it.copy(
                setupShown = true,
                setupName = if (player <= 1) it.externalDevice?.name.orEmpty() else "",
                setupPads = graph.setupPadsNow(it.devices, it.externalDevice),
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
                        setupTargetFor(player, graph, state.value.devices, state.value.externalDevice)
                    }
                val found = elapsed()
                if (foundTarget == null) {
                    refuseSetup(R.string.mirror_turn_this_controller_on)
                    return@launch
                }
                state.update { it.copy(setupName = foundTarget.name) }
                val reading =
                    try {
                        !foundTarget.undocked ||
                            withContext(io) { undocked.open(foundTarget.key, checkNotNull(foundTarget.source), player) }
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
                AppLog.i(
                    TAG,
                    "Setup open player $player source=${foundTarget.source ?: "mirror"} undocked=${foundTarget.undocked}",
                )
                state.update {
                    it.copy(
                        setupPlayer = player,
                        setupUndocked = foundTarget.undocked,
                    )
                }
                padLayout.open(foundTarget.key.model().value)
                state.update { it.copy(setupFaceLink = withContext(io) { graph.faceLink(foundTarget.key) }) }
                controllerTest.open(
                    foundTarget.name,
                    player = player,
                    probe = !foundTarget.undocked,
                    key = foundTarget.key,
                    sourcePath = foundTarget.source ?: foundTarget.nodePath,
                    axesRestAtZero = foundTarget.undocked,
                )
                remapEditor.open(foundTarget.name, foundTarget.key, player)
                state.update { it.copy(setupPads = graph.setupPadsNow(it.devices, it.externalDevice)) }
                controllerTest.state.first { it.open }
                AppLog.i(
                    TAG,
                    "Setup for player $player ready in ${elapsed()} ms: found ${found}ms, read ${read - found}ms",
                )
            }
    }

    fun close() {
        opening?.cancel()
        opening = null
        switching?.cancel()
        switching = null
        replacing = false
        navigation.close()
        scope.launch {
            if (mappingWizard.state.value.open) mappingWizard.cancelAndWait()
            controllerTest.close()
            remapEditor.close()
            target = null
            undocked.close()
            padLayout.close()
            state.update {
                it.copy(
                    setupPlayer = 1,
                    setupUndocked = false,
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
        if (mappingWizard.state.value.open) return
        mappingWizard.opening(openTarget.name)
        scope.launch {
            val started = System.nanoTime()
            val source = mappingSourceFor(openTarget, graph)
            val (current, meaning) =
                withContext(io) {
                    // Only the supervisor's pushes record what is in force; right after the app starts
                    // there may not have been one yet. Resolve now rather than guess, because guessing
                    // "a profile applies" on a pad the console translates would save one that never does.
                    val resolved =
                        if (openTarget.player > 1) {
                            source?.let { graph.dockPadBindingsFor(key, it) }
                            graph.currentProfile(key)
                        } else {
                            graph.currentProfile(key)
                                ?: source?.let {
                                    graph.bindingsFor(key, it)
                                    graph.currentProfile(key)
                                }
                        }
                    resolved to source?.let { graph.meaningFor(key, it, openTarget.player) }
                }
            // Both screens edit the same remaps whenever a profile already makes the pad playable.
            // A pad with no usable profile still needs Press to Map to write one.
            val asRemaps =
                current?.source == ProfileSource.Firmware ||
                    current?.source == ProfileSource.User ||
                    current?.source is ProfileSource.Database
            val read = (System.nanoTime() - started) / NANOS_PER_MS
            controllerTest.pause()
            val stopped = (System.nanoTime() - started) / NANOS_PER_MS - read
            AppLog.i(
                TAG,
                "Press to Map for player ${openTarget.player}: source=${source ?: "none"} " +
                    "profile=${current?.source} asRemaps=$asRemaps meaning=${meaning != null} " +
                    "read ${read}ms, stopping the test ${stopped}ms",
            )
            // Closed while it was reading: nothing to open.
            if (!mappingWizard.state.value.loading) return@launch
            mappingWizard.open(
                openTarget.name,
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
            )
        }
    }

    /** Light presses as the console receives them (true), with nothing on screen moving, or stop. */
    fun setTesting(on: Boolean) {
        if (on) controllerTest.resume() else scope.launch { controllerTest.pause() }
    }

    /** The wizard wrote its profile: back to the live view, which now shows it. */
    fun mappingSaved() {
        val changed = mappingWizard.state.value.wizard.changed
        val refused = mappingWizard.state.value.saveRefused
        mappingWizard.close()
        remapEditor.reload()
        controllerTest.resume()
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

    /** Leave Press to Map and light the pad again. */
    fun cancelMapping() {
        mappingWizard.cancel()
        controllerTest.resume()
    }

    /**
     * Put this pad back exactly as the console first detected it: drop the user's own profiles
     * and every remap, handing it back to the database or the firmware. Other pads of the same model
     * keep theirs.
     */
    fun resetToDefault() {
        val key = target?.key ?: state.value.externalDevice?.mappingKey ?: return
        scope.launch {
            val reset =
                withContext(io) {
                    // The emptied per-pad record also hides the model-wide one it would fall back to.
                    val cleared = graph.profileRepository.clearUsers(key)
                    val emptied = graph.profileRepository.saveRemaps(key, Remaps())
                    graph.forgetResolvedProfiles()
                    graph.settingsRepository.bumpConfigGeneration()
                    cleared && emptied
                }
            remapEditor.reload()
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
