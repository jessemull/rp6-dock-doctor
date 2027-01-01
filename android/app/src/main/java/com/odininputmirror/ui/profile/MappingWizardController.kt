package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.MappingWizard
import com.odininputmirror.domain.profile.PressTracker
import com.odininputmirror.domain.profile.PressVerdict
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.profile.WizardState
import com.odininputmirror.domain.profile.WizardStep
import com.odininputmirror.domain.profile.WizardVerdict
import com.odininputmirror.domain.profile.remapsFromFreshPresses
import com.odininputmirror.domain.profile.wizardSteps
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.repository.PressSource
import com.odininputmirror.domain.repository.ProfileRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the caller has already read of the pad, so it is not read again. */
class KnownPad(
    /** What the pad declares; null reads it. */
    val layout: Layout? = null,
    /** Awaited before each capture opens; false means the pad is not what was read, so none does. */
    val whenReady: suspend () -> Boolean = { true },
)

data class WizardUiState(
    val open: Boolean = false,
    val controllerName: String = "",
    val steps: List<WizardStep> = emptyList(),
    val wizard: WizardState = WizardState(),
    /** Shown instead of the steps when the wizard cannot run (no mirror, unreadable pads). */
    val blocker: MappingBlocker? = null,
    /** With [paused]: forwarding stopped under a mapping already begun, which is kept. */
    val interrupted: Boolean = false,
    /** Set once the profile has been written, so the screen can move on to the test view. */
    val saved: Boolean = false,
    /** With [saved]: the stored record is from a newer version of the app, so nothing was written. */
    val saveRefused: Boolean = false,
    /** Navigating instead of mapping: the controller moves around the screen, to pick a step or a control. */
    val paused: Boolean = false,
    /** The control being held, once it has been held long enough to show. */
    val held: CaptureResult? = null,
    /** What holding it that long does. */
    val holdAction: HoldAction = HoldAction.NAVIGATE,
    /** Which hold of this gesture is filling: each one restarts the bar, which fills over [holdCycleMs]. */
    val holdCycle: Int = 0,
    val holdCycleMs: Long = 0,
    /** Press to Map was asked for and the controller is still being read. */
    val loading: Boolean = false,
    /** Asking whether to save what was pressed: nothing is listening, and nothing is written until Save. */
    val confirming: Boolean = false,
    /** Save was chosen and is being written: it can no longer be discarded or pressed again. */
    val saving: Boolean = false,
) {
    val current: WizardStep? get() = steps.getOrNull(wizard.index)

    /** Every control has been asked for: what is left is choosing one to redo, or saving. */
    val reviewing: Boolean get() = open && blocker == null && steps.isNotEmpty() && wizard.done && !saved

    /** A capture step is open or about to be: the controller's presses belong to it. */
    val listening: Boolean
        get() = open && blocker == null && steps.isNotEmpty() && !paused && !confirming && !wizard.done && !saved
}

/** What holding a control during Press to Map does. */
enum class HoldAction { PREVIOUS, NEXT, NAVIGATE }

private fun holdActionOf(role: GamepadRole?): HoldAction =
    when (role) {
        GamepadRole.LEFTSHOULDER -> HoldAction.PREVIOUS
        GamepadRole.RIGHTSHOULDER -> HoldAction.NEXT
        else -> HoldAction.NAVIGATE
    }

/**
 * Drives the guided mapping: one role at a time, each filled by a press the daemon captures.
 *
 * Every press comes from the daemon, because while the mirror runs the controller is grabbed and its
 * node unlinked: the app never sees it. The rules — what a press becomes, what is refused — live in
 * [MappingWizard]; this only moves presses in and the result out.
 *
 * Nothing moves on by itself: a step waits for a press that counts, taken when it is let go. Held
 * instead, L1 goes to the previous step and R1 to the next, by what they are on the controller now,
 * and on again for as long as they stay held;
 * any other control (or Home) switches to navigating, which closes the capture so the controller
 * moves around the screen, and B switches back. Done, or the last step, asks whether to save, and
 * only Save writes anything.
 */
class MappingWizardController(
    private val profiles: ProfileRepository,
    private val devices: InputDeviceRepository,
    private val process: PressSource,
    private val settings: MirrorSettingsRepository,
    private val runtime: MirrorRuntimeRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    /** Injectable for virtual-time tests. */
    private val nowMs: () -> Long = ::monotonicMs,
    /** The mapping was written, and the config generation that carries it raised. */
    private val onSaved: () -> Unit = {},
) {
    private val _state = MutableStateFlow(WizardUiState())
    val state: StateFlow<WizardUiState> = _state.asStateFlow()

    private var wizard: MappingWizard? = null
    private var read: Layout? = null
    private var key: MappingKey? = null
    private var poller: Job? = null

    // Dropping the capture, which the next one waits for so it is never the one dropped.
    private var closing: Job? = null

    /** What is pressed is saved as changes to the buttons, and the pad's profile stays as it is. */
    var asRemaps = false
        private set
    private var faceLink = FaceLink.NONE
    private var player = 1

    // What [open] started, until the steps are up. Closing cancels it, so it does not open mapping again.
    private var opening: Job? = null

    /** Open, or about to be: closing the setup screen has to cancel either. */
    val inUse: Boolean get() = _state.value.open || opening?.isActive == true

    // A capture opened for this mapping.
    @Volatile
    private var listened = false

    // Off the screen, no capture is opened: the daemon forwards nothing to games while one is.
    private var shown = true
    private var whenReady: suspend () -> Boolean = { true }
    private var roleOf: (Int) -> GamepadRole? = { null }
    private var roleOfAxis: (Int, Int) -> GamepadRole? = { _, _ -> null }
    private var roleTargetOf: (Int) -> RoleTarget? = { null }
    private var roleTargetOfAxis: (Int, Int) -> RoleTarget? = { _, _ -> null }

    /** Up at once while what [open] needs is read, so the screen answers the press that asked for it. */
    fun opening(controllerName: String) {
        if (_state.value.open) return
        _state.value = WizardUiState(open = true, controllerName = controllerName, loading = true)
    }

    /** Start mapping every control this target has, from the first. */
    fun open(
        controllerName: String,
        key: MappingKey,
        startFrom: SdlMapping?,
        /** The console already translates this pad: save what is pressed as remaps, not a profile. */
        asRemaps: Boolean = false,
        /** 1 for Player 1; 2–4 maps the pad behind that Dock Pad. */
        player: Int = 1,
        /** The node the pad is read through: a Dock Pad's source, or Player 1's undocked. Null: the mirror's. */
        sourcePath: String? = null,
        /** Screen names of the face buttons. Empty leaves profile roles as the screen names. */
        faceLink: FaceLink = FaceLink.NONE,
        known: KnownPad = KnownPad(),
        /** What a button code is on the controller as it plays now, for the L1 and R1 holds. */
        roleOf: (Int) -> GamepadRole? = { null },
        /** What an axis half is on the controller as it plays now, for saving remaps. */
        roleOfAxis: (Int, Int) -> GamepadRole? = { _, _ -> null },
        /** The role and stick half a button currently is, for saving remaps. */
        roleTargetOf: (Int) -> RoleTarget? = { code -> roleOf(code)?.let(::RoleTarget) },
        /** The role and stick half an axis currently is, for saving remaps. */
        roleTargetOfAxis: (Int, Int) -> RoleTarget? = { code, sign -> roleOfAxis(code, sign)?.let(::RoleTarget) },
    ) {
        if (_state.value.open && !_state.value.loading) return
        whenReady = known.whenReady
        this.roleOf = roleOf
        this.roleOfAxis = roleOfAxis
        this.roleTargetOf = roleTargetOf
        this.roleTargetOfAxis = roleTargetOfAxis
        this.key = key
        this.asRemaps = asRemaps
        this.faceLink = faceLink
        this.player = player
        listened = false
        opening?.cancel()
        opening =
            scope.launch {
                val (traits, declared) =
                    withContext(ioDispatcher) {
                        val source = sourcePath ?: if (player > 1) null else runtime.getRuntime().source
                        val target = if (player > 1) devices.dockPadTraits() else devices.targetTraits()
                        target to
                            (
                                known.layout ?: source?.let {
                                    runCatching { devices.readNodeLayout(it) }
                                        .onFailure { error -> AppLog.w(TAG, "Could not read the pad's layout", error) }
                                        .getOrNull()
                                }
                            )
                    }
                ensureActive()
                if (traits == null || declared == null) {
                    _state.value =
                        WizardUiState(
                            open = true,
                            controllerName = controllerName,
                            blocker = MappingBlocker.ControllersUnreadable,
                        )
                    return@launch
                }
                val slots = mappingSlots(traits).map { it.namedOnScreen(faceLink) }
                val steps = wizardSteps(slots)
                if (steps.isEmpty()) {
                    _state.value =
                        WizardUiState(
                            open = true,
                            controllerName = controllerName,
                            blocker = MappingBlocker.NotMappable,
                        )
                    return@launch
                }
                val built = MappingWizard(steps, declared, startFrom?.let(faceLink::screenMapping))
                wizard = built
                read = declared
                AppLog.i(
                    TAG,
                    "Press to Map open player $player asRemaps=$asRemaps source=${sourcePath ?: "mirror"} " +
                        "steps=${steps.size} layoutKeys=${declared.keys.size}",
                )
                _state.value =
                    WizardUiState(
                        open = true,
                        controllerName = controllerName,
                        steps = steps,
                        wizard = built.start(),
                        paused = !shown,
                    )
                if (shown) listen()
            }
    }

    /** Leave this control as it is and ask for the next, or resume after a redo. */
    fun skip() = move { it.skip(_state.value.wizard) }

    fun back() = move { it.back(_state.value.wizard) }

    /** Ask for [role] again. A stick walks its tilts and its click, then returns. */
    fun redo(role: GamepadRole) {
        move { it.redo(_state.value.wizard, role) }
    }

    /** Stop listening, so the controller can move around the screen. */
    fun pause() {
        val now = _state.value
        if (!now.open || now.loading || now.paused || now.reviewing || now.confirming) return
        dropCapture()
        _state.update { it.copy(paused = true, held = null, wizard = it.wizard.copy(notice = null)) }
    }

    /** Whether the screen is showing. Leaving it switches to navigating, which closes the capture. */
    fun setShown(showing: Boolean) {
        shown = showing
        if (!showing) pause()
    }

    /** Listen again for the step the wizard is on. */
    fun resume() = move { _state.value.wizard }

    /** Ask whether to save, from wherever the mapping is. */
    fun done() {
        val now = _state.value
        if (!now.open || now.loading || now.saved || now.blocker != null) return
        confirm()
    }

    /** Leave the question unanswered: back to mapping, or after the last step, to choosing a control to redo. */
    fun keepGoing() {
        if (!_state.value.confirming || _state.value.saving) return
        if (_state.value.wizard.done) {
            _state.update { it.copy(confirming = false, paused = true) }
        } else {
            _state.update { it.copy(confirming = false) }
            move { _state.value.wizard }
        }
    }

    /** Save what has been captured so far; roles never reached are forwarded as the pad reports. */
    fun finishLeavingRest() {
        val built = wizard ?: return
        val layout = read ?: return
        val profileKey = key ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true) }
        val listener = poller
        stopListening()
        val finished = _state.value.wizard
        val steps = _state.value.steps
        val mapping = built.finish(finished)
        val remapMode = asRemaps
        val capturing = player
        scope.launch(ioDispatcher) {
            listener?.join()
            process.endCapture(capturing)
            // One unit: a cancel between the save and the bump would store a profile the daemon never
            // hears about until something unrelated restarts it.
            var refused = false
            withContext(NonCancellable) {
                // Nothing pressed means the pre-fill was only looked at: saving it would freeze a
                // database profile into a user one that no database update could ever reach again.
                if (mapping.entries.isNotEmpty() && finished.changed) {
                    if (remapMode) {
                        val current = faceLink.screenRemaps(profiles.remaps(profileKey))
                        val freshPressed =
                            finished.stepPresses.mapNotNull { (index, press) ->
                                val step = steps.getOrNull(index) ?: return@mapNotNull null
                                if (step.role !in finished.fresh) return@mapNotNull null
                                RoleTarget(step.role, step.direction) to press
                            }
                        val saved =
                            faceLink.profileRemaps(
                                remapsFromFreshPresses(freshPressed, { press -> roleTargetOfPress(press) }, current),
                            )
                        AppLog.i(
                            TAG,
                            "Press to Map save player $capturing presses=${describePresses(
                                freshPressed,
                                ::roleTargetOfPress,
                            )} " +
                                "before=${describeRemaps(current)} after=${describeRemaps(saved)}",
                        )
                        refused = !profiles.saveRemaps(profileKey, saved)
                    } else {
                        // A new profile already encodes these presses. Writing the same changes as
                        // remaps too would apply them twice. Existing remaps stay as they are.
                        refused =
                            !profiles.saveUser(profileKey, UserProfile(faceLink.profileMapping(mapping), layout))
                    }
                    settings.bumpConfigGeneration()
                    onSaved()
                }
            }
            withContext(mainDispatcher) {
                // Closed while it was writing: there is no screen left to move on.
                _state.update { if (it.saving) it.copy(saved = true, saveRefused = refused) else it }
            }
        }
    }

    /** Leave without writing anything. */
    fun cancel() {
        dropCapture()
        reset()
    }

    /** [cancel], returning once the daemon has dropped the capture, so a monitor can follow safely. */
    suspend fun cancelAndWait() {
        val listener = poller
        poller = null
        val capturing = player
        reset()
        listener?.cancelAndJoin()
        withContext(ioDispatcher) { process.endCapture(capturing) }
    }

    /** Close after a save (the screen has moved on). */
    fun close() {
        stopListening()
        reset()
    }

    private fun reset() {
        opening?.cancel()
        opening = null
        whenReady = { true }
        roleOf = { null }
        roleOfAxis = { _, _ -> null }
        roleTargetOf = { null }
        roleTargetOfAxis = { _, _ -> null }
        wizard = null
        read = null
        key = null
        asRemaps = false
        faceLink = FaceLink.NONE
        _state.value = WizardUiState()
    }

    private fun move(change: (MappingWizard) -> WizardState) {
        val built = wizard ?: return
        _state.update { it.copy(wizard = change(built), paused = false, interrupted = false, held = null) }
        if (_state.value.wizard.done) confirm() else listen()
    }

    // Close the capture and ask whether to save.
    private fun confirm() {
        dropCapture()
        _state.update {
            it.copy(
                paused = false,
                interrupted = false,
                held = null,
                confirming = true,
                wizard = it.wizard.copy(notice = null),
            )
        }
    }

    /**
     * Open a press capture and poll its log until the current step is filled.
     *
     * Opening and polling are one coroutine so the log is cleared before anything reads it: as two,
     * a press left over from the previous step could fill the next one. A step is answered when the
     * controller is let go, so whatever else the gesture moved (a trigger's end-of-travel button, a
     * stick wobbling under a click) is part of it and never answers the next one.
     */
    private fun listen() {
        poller?.cancel()
        val dropped = closing
        poller =
            scope.launch(ioDispatcher) {
                dropped?.join()
                if (!whenReady()) return@launch
                if (!reopenCapture()) return@launch
                val presses = PressTracker()
                var offset = 0L
                var renewedAt = nowMs()
                while (isActive) {
                    // The daemon drops a capture left alone for 30s, so a step waiting on the user is
                    // renewed well before then; renewing keeps what is held.
                    if (nowMs() - renewedAt >= CAPTURE_RENEW_MS) {
                        if (!beginCapture()) return@launch
                        renewedAt = nowMs()
                    }
                    val log = process.readCaptures(offset)
                    offset = log.offset
                    val verdict =
                        log.results
                            .filterIsInstance<CaptureResult.Press>()
                            .firstNotNullOfOrNull { verdictOf(presses, it) } ?: presses.tick(nowMs())
                    if (verdict is PressVerdict.Hold && withContext(mainDispatcher) { shortcut(verdict) }) {
                        return@launch
                    }
                    showHold(presses)
                    if (verdict is PressVerdict.Commit) {
                        val built = wizard ?: return@launch
                        val outcome =
                            built.accept(
                                _state.value.wizard,
                                verdict.result,
                                hasRole = !asRemaps || roleTargetOfPress(verdict.result) != null,
                            )
                        val step = _state.value.current
                        AppLog.i(
                            TAG,
                            "Press to Map player $player step=${step?.role} dir=${step?.direction} " +
                                "press=${describeMappingPress(
                                    verdict.result,
                                )} arrives=${roleTargetOfPress(verdict.result)} " +
                                "verdict=${outcome.verdict}",
                        )
                        withContext(mainDispatcher) { _state.update { it.copy(wizard = outcome.state) } }
                        if (outcome.verdict == WizardVerdict.ACCEPTED && outcome.state.done) {
                            withContext(mainDispatcher) { confirm() }
                            return@launch
                        }
                        // A refused press keeps the step: its notice says why, and the user presses again.
                        presses.reset()
                        if (!reopenCapture()) return@launch
                        offset = 0L
                        renewedAt = nowMs()
                    }
                    delay(POLL_INTERVAL_MS)
                }
            }
    }

    private fun roleTargetOfPress(press: CaptureResult): RoleTarget? =
        when (press) {
            is CaptureResult.Button -> roleTargetOf(press.code)
            is CaptureResult.AxisButton -> roleTargetOfAxis(press.code, press.sign)
            is CaptureResult.Press ->
                if (press.axis) roleTargetOfAxis(press.code, press.sign) else roleTargetOf(press.code)
            else -> null
        }

    // Home switches to navigating at once: no step ever asks for it.
    private fun verdictOf(
        presses: PressTracker,
        press: CaptureResult.Press,
    ): PressVerdict? =
        if (press.down && !press.axis && press.code in HOME_CODES) {
            PressVerdict.Hold(null)
        } else {
            presses.feed(press, nowMs())
        }

    // L1 and R1 step back and on, again each time the hold repeats, with the capture left open; anything
    // else, A included, switches to navigating once, so a pad whose A is not yet where the app thinks
    // it is can still get out. True when listening is over.
    private fun shortcut(hold: PressVerdict.Hold): Boolean {
        val built = wizard ?: return true
        val action = holdActionOf(hold.held?.takeIf { !it.axis }?.let { roleOf(it.code) })
        if (action == HoldAction.NAVIGATE) {
            if (hold.count == 1) pause()
            return hold.count == 1
        }
        val now = _state.value.wizard
        val next = if (action == HoldAction.NEXT) built.skip(now) else built.back(now)
        _state.update { it.copy(wizard = next) }
        if (next.done) confirm()
        return next.done
    }

    // Only when what shows changes: the screen fills the bar itself, every frame, from these.
    private suspend fun showHold(presses: PressTracker) {
        val now = nowMs()
        val held = presses.holdingControl.takeIf { presses.holding(now) }
        val cycle = presses.holdCount
        if (held == _state.value.held && cycle == _state.value.holdCycle) return
        val ms = presses.untilNextHold(now)
        val action = holdActionOf((held as? CaptureResult.Button)?.let { roleOf(it.code) })
        withContext(mainDispatcher) {
            _state.update { it.copy(held = held, holdAction = action, holdCycle = cycle, holdCycleMs = ms) }
        }
    }

    /** Clear the log and open a fresh capture. False means the mirror is not listening. */
    private suspend fun reopenCapture(): Boolean {
        process.clearCaptures()
        return beginCapture()
    }

    private suspend fun beginCapture(): Boolean {
        if (process.beginCapture(CaptureKind.PRESS, player)) {
            listened = true
            return true
        }
        withContext(mainDispatcher) {
            _state.update {
                // Once begun there are presses to lose, so it waits: any step asked for tries again.
                if (listened) {
                    it.copy(paused = true, interrupted = true, held = null)
                } else {
                    it.copy(blocker = MappingBlocker.WizardNeedsForwarding)
                }
            }
        }
        return false
    }

    private fun stopListening() {
        poller?.cancel()
        poller = null
    }

    // Stop listening, then drop the capture once the poller has really left.
    private fun dropCapture() {
        val listener = poller
        stopListening()
        val capturing = player
        closing =
            scope.launch(ioDispatcher) {
                listener?.join()
                process.endCapture(capturing)
            }
    }

    private companion object {
        const val TAG = "MappingWizard"
        const val POLL_INTERVAL_MS = 80L
        const val CAPTURE_RENEW_MS = 20_000L

        // BTN_MODE, KEY_HOMEPAGE and KEY_HOME.
        val HOME_CODES = setOf(0x13c, 172, 102)
    }
}

private fun describePresses(
    pressed: List<Pair<RoleTarget, CaptureResult>>,
    roleOf: (CaptureResult) -> RoleTarget?,
): String =
    pressed.joinToString { (wanted, press) ->
        "${wanted.role}${if (wanted.direction == 0) "" else wanted.direction}<-${describeMappingPress(press)}" +
            "/${roleOf(press)}"
    }

private fun describeMappingPress(press: CaptureResult): String =
    when (press) {
        is CaptureResult.Button -> "b${press.code.toString(16)}"
        is CaptureResult.AxisButton -> "a${press.code.toString(16)}:${press.sign}"
        is CaptureResult.Press ->
            if (press.axis) "a${press.code.toString(16)}:${press.sign}" else "b${press.code.toString(16)}"
        else -> press.toString()
    }

private fun describeRemaps(remaps: Remaps): String =
    (
        remaps.map.entries.map { "${it.key}->${it.value.role}" } +
            remaps.halves.entries.map { "${it.key.role}${it.key.direction}->${it.value.role}${it.value.direction}" }
    ).joinToString()
        .ifEmpty { "none" }
