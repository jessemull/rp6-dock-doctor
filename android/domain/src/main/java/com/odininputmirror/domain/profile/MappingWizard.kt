package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon

/** One step of the guided mapping: which role, what to tell the user, and what to highlight. */
data class WizardStep(
    val role: GamepadRole,
    val prompt: String,
    val icon: SlotIcon,
    /** A stick step's end of the axis: 1 for right or down, -1 for left or up. 0 for anything else. */
    val direction: Int = 0,
)

/** What the last press did. */
enum class WizardVerdict { ACCEPTED, REFUSED, IGNORED }

data class WizardState(
    val index: Int = 0,
    val captured: Map<GamepadRole, SdlSource> = emptyMap(),
    /** Why the last press was refused, for the screen. */
    val notice: String? = null,
    val total: Int = 0,
    /** Roles pressed in THIS session, as opposed to pre-filled from the profile in force. */
    val fresh: Set<GamepadRole> = emptySet(),
    /** What was pressed for each fresh role, so the screen can show both halves of the pair. */
    val pressed: Map<GamepadRole, CaptureResult> = emptyMap(),
    /** What was pressed for each step this session, including both ends of a stick axis. */
    val stepPresses: Map<Int, CaptureResult> = emptyMap(),
    /** Redoing one control or one stick: after the last of those steps, go to the first unset one. */
    val redoing: Boolean = false,
    /** First step of the current redo; Back from there leaves the redo. */
    val jumpStart: Int? = null,
    /** Last step of the current redo. */
    val jumpEnd: Int? = null,
) {
    val done: Boolean get() = index >= total

    /** False until something was pressed: a pre-fill skipped through is not worth saving. */
    val changed: Boolean get() = fresh.isNotEmpty()
}

data class WizardOutcome(
    val state: WizardState,
    val verdict: WizardVerdict,
)

// The order the controls sit on a pad, so the user's hand moves across it once: each stick's tilts,
// then its click, before the next stick.
private val STEP_ORDER =
    listOf(
        GamepadRole.A,
        GamepadRole.B,
        GamepadRole.X,
        GamepadRole.Y,
        GamepadRole.LEFTSHOULDER,
        GamepadRole.RIGHTSHOULDER,
        GamepadRole.LEFTTRIGGER,
        GamepadRole.RIGHTTRIGGER,
        GamepadRole.DPUP,
        GamepadRole.DPDOWN,
        GamepadRole.DPLEFT,
        GamepadRole.DPRIGHT,
        GamepadRole.BACK,
        GamepadRole.START,
        GamepadRole.LEFTX,
        GamepadRole.LEFTY,
        GamepadRole.LEFTSTICK,
        GamepadRole.RIGHTX,
        GamepadRole.RIGHTY,
        GamepadRole.RIGHTSTICK,
        GamepadRole.M1,
        GamepadRole.M2,
    )

/** What the role is called on screen, in prompts and in "already used" notices. */
fun roleLabel(role: GamepadRole): String =
    when (role) {
        GamepadRole.A -> "A"
        GamepadRole.B -> "B"
        GamepadRole.X -> "X"
        GamepadRole.Y -> "Y"
        GamepadRole.BACK -> "View"
        GamepadRole.START -> "Menu"
        GamepadRole.M1 -> "M1"
        GamepadRole.M2 -> "M2"
        GamepadRole.LEFTSTICK -> "Left stick click"
        GamepadRole.RIGHTSTICK -> "Right stick click"
        GamepadRole.LEFTSHOULDER -> "Left bumper"
        GamepadRole.RIGHTSHOULDER -> "Right bumper"
        GamepadRole.DPUP -> "D-pad up"
        GamepadRole.DPDOWN -> "D-pad down"
        GamepadRole.DPLEFT -> "D-pad left"
        GamepadRole.DPRIGHT -> "D-pad right"
        GamepadRole.LEFTX -> "Left stick left/right"
        GamepadRole.LEFTY -> "Left stick up/down"
        GamepadRole.RIGHTX -> "Right stick left/right"
        GamepadRole.RIGHTY -> "Right stick up/down"
        GamepadRole.LEFTTRIGGER -> "Left trigger"
        GamepadRole.RIGHTTRIGGER -> "Right trigger"
        GamepadRole.SYSTEM_HOME -> "Home"
        GamepadRole.SYSTEM_BACK -> "Back"
    }

/**
 * One step per role this target has a slot for, in pad order. A stick axis is two steps: a tilt toward
 * its positive end (right, down), whose sign gives its orientation, then toward the other end, which
 * has to move the same axis the other way.
 */
fun wizardSteps(slots: List<MappingSlot>): List<WizardStep> {
    val byRole = slots.groupBy { it.role }
    return STEP_ORDER.flatMap { role ->
        val roleSlots = byRole[role] ?: return@flatMap emptyList()
        if (role.isStick) {
            val positive = roleSlots.firstOrNull { it.roleDirection > 0 } ?: return@flatMap emptyList()
            val negative = roleSlots.firstOrNull { it.roleDirection < 0 } ?: positive
            val stick = if (role == GamepadRole.LEFTX || role == GamepadRole.LEFTY) "Left" else "Right"
            val horizontal = role == GamepadRole.LEFTX || role == GamepadRole.RIGHTX
            listOf(
                WizardStep(role, "$stick Stick ${if (horizontal) "Right" else "Down"}", positive.icon, 1),
                WizardStep(role, "$stick Stick ${if (horizontal) "Left" else "Up"}", negative.icon, -1),
            )
        } else {
            val prompt =
                when (role) {
                    GamepadRole.LEFTSTICK -> "Left Stick Press"
                    GamepadRole.RIGHTSTICK -> "Right Stick Press"
                    else -> "Press ${roleLabel(role)}"
                }
            listOf(WizardStep(role, prompt, roleSlots.first().icon))
        }
    }
}

/**
 * The guided mapping, as pure state transitions: the screen feeds it presses from the daemon's
 * capture and shows the state it returns. Captures arrive as codes on the node the daemon reads and
 * are kept as SDL indices over that node's [read] layout, so the result is a profile in the same
 * format as a database entry, fingerprinted with the same layout.
 */
class MappingWizard(
    val steps: List<WizardStep>,
    private val read: Layout,
    private val startFrom: SdlMapping? = null,
) {
    private val stepRoles = steps.map { it.role }.toSet()

    fun start(): WizardState {
        val captured = startFrom?.entries?.filterKeys { it in stepRoles }.orEmpty()
        // Prefill is kept for skip and save. The walk still starts at the first control: a database
        // profile already names every role, and treating that as done would open on the last step.
        return WizardState(
            index = 0,
            captured = captured,
            total = steps.size,
        )
    }

    /**
     * @param hasRole false when the press is nothing on the controller as it plays, so it could not be
     *   saved as a remap: it is refused rather than shown as set.
     */
    fun accept(
        state: WizardState,
        result: CaptureResult,
        hasRole: Boolean = true,
    ): WizardOutcome {
        val step = steps.getOrNull(state.index) ?: return WizardOutcome(state, WizardVerdict.IGNORED)
        if (!hasRole && (result is CaptureResult.Button || result is CaptureResult.AxisButton)) {
            return WizardOutcome(state.copy(notice = NOT_REPORTED), WizardVerdict.REFUSED)
        }
        if (step.role.isStick) {
            stickRefusal(state, result)?.let {
                return WizardOutcome(state.copy(notice = it), WizardVerdict.REFUSED)
            }
        }
        // The other end of an axis set this session only has to agree with it; it sets nothing new.
        if (step.direction < 0 && step.role in state.fresh) return confirmOtherEnd(state, step, result)
        val source = toSource(step, result) ?: return withoutSource(state, result)
        // The same control may fill more than one role: B and Y can both act as A, as on the
        // browse screen. The earlier role keeps its assignment.
        val captured = state.captured + (step.role to source)
        val pressed = state.pressed + (step.role to result)
        val filled =
            state.copy(
                captured = captured,
                notice = null,
                fresh = state.fresh + step.role,
                pressed = pressed,
                stepPresses = latest(state, result),
            )
        return WizardOutcome(advance(filled), WizardVerdict.ACCEPTED)
    }

    /** Why [result] cannot be one end of a stick; null when it can. */
    private fun stickRefusal(
        state: WizardState,
        result: CaptureResult,
    ): String? =
        when {
            // A stick step is a tilt: a click there is the stick's own button, which has a step of its own.
            result is CaptureResult.Button -> "Tilt the stick for this one, without clicking it."
            result !is CaptureResult.AxisButton -> null
            // A d-pad on a stick step would drive the stick one way only and take the d-pad away.
            result.code in ABS_HAT0X..ABS_HAT3Y -> "Tilt the stick for this one, not the D-pad."
            // A trigger rests at one end of its travel, so it cannot drive a stick both ways.
            isTriggerAxis(result.code, state) -> "Tilt the stick for this one, not a trigger."
            else -> null
        }

    /** A press on a control the layout does not name is refused; a result that never answers a step is ignored. */
    private fun withoutSource(
        state: WizardState,
        result: CaptureResult,
    ): WizardOutcome =
        if (result is CaptureResult.Forwarded ||
            result is CaptureResult.Raw ||
            result is CaptureResult.Rest ||
            result is CaptureResult.Press ||
            result is CaptureResult.Stick
        ) {
            WizardOutcome(state, WizardVerdict.IGNORED)
        } else {
            WizardOutcome(
                state.copy(notice = NOT_REPORTED),
                WizardVerdict.REFUSED,
            )
        }

    // The codes that only triggers use, and whatever this profile already reads a trigger from.
    private fun isTriggerAxis(
        code: Int,
        state: WizardState,
    ): Boolean {
        if (code == ABS_GAS || code == ABS_BRAKE) return true
        val index = SdlJoystickIndex.axisIndexOf(code, read.axes) ?: return false
        return TRIGGER_ROLES.any { (state.captured[it] as? SdlSource.Axis)?.index == index }
    }

    private fun confirmOtherEnd(
        state: WizardState,
        step: WizardStep,
        result: CaptureResult,
    ): WizardOutcome {
        val press = result as? CaptureResult.AxisButton ?: return WizardOutcome(state, WizardVerdict.IGNORED)
        val axis = state.captured[step.role] as? SdlSource.Axis ?: return WizardOutcome(state, WizardVerdict.IGNORED)
        // Inverted, the positive end was a push toward the axis's negative values, so this end is positive.
        val expected = if (axis.inverted) 1 else -1
        if (SdlJoystickIndex.axisIndexOf(press.code, read.axes) != axis.index || press.sign != expected) {
            return WizardOutcome(
                state.copy(notice = "Tilt the same stick ${otherWay(step)}."),
                WizardVerdict.REFUSED,
            )
        }
        return WizardOutcome(
            advance(state.copy(notice = null, stepPresses = latest(state, press))),
            WizardVerdict.ACCEPTED,
        )
    }

    // Newest last, a redone step included: where one control answered two steps, the later press stands.
    private fun latest(
        state: WizardState,
        result: CaptureResult,
    ): Map<Int, CaptureResult> = state.stepPresses - state.index + (state.index to result)

    private fun otherWay(step: WizardStep): String =
        if (step.role == GamepadRole.LEFTX || step.role == GamepadRole.RIGHTX) "to the left" else "up"

    // A redo walks its own steps, then the earliest control that is still unset.
    private fun advance(state: WizardState): WizardState {
        val end = state.jumpEnd
        return when {
            state.redoing && end != null && state.index < end -> state.copy(index = state.index + 1)
            state.redoing -> finishJump(state)
            // A stick axis is two steps of the same role: after the first tilt, ask for the other end.
            steps.getOrNull(state.index)?.direction == 1 -> state.copy(index = state.index + 1)
            else -> state.copy(index = firstUnset(state.fresh))
        }
    }

    fun skip(state: WizardState): WizardState {
        val end = state.jumpEnd
        return if (state.redoing && end != null && state.index < end) {
            state.copy(index = state.index + 1, notice = null)
        } else if (state.redoing) {
            finishJump(state).copy(notice = null)
        } else {
            state.copy(index = firstUnset(state.fresh, state.index + 1), notice = null)
        }
    }

    fun back(state: WizardState): WizardState {
        val start = state.jumpStart
        return if (state.redoing && start != null && state.index <= start) {
            finishJump(state).copy(notice = null)
        } else {
            state.copy(index = (state.index - 1).coerceAtLeast(0), notice = null)
        }
    }

    /** Ask for [role] again. A stick walks its four tilts and its click. */
    fun redo(
        state: WizardState,
        role: GamepadRole,
    ): WizardState {
        val range = jumpRange(role) ?: return state
        return state.copy(
            index = range.first,
            notice = null,
            redoing = true,
            jumpStart = range.first,
            jumpEnd = range.last,
        )
    }

    private fun finishJump(state: WizardState): WizardState =
        state.copy(
            index = firstUnset(state.fresh),
            redoing = false,
            jumpStart = null,
            jumpEnd = null,
        )

    private fun firstUnset(
        fresh: Set<GamepadRole>,
        from: Int = 0,
    ): Int = (from until steps.size).firstOrNull { steps[it].role !in fresh } ?: steps.size

    private fun jumpRange(role: GamepadRole): IntRange? {
        val roles = stickWalkRoles(role) ?: setOf(role)
        val indices = steps.indices.filter { steps[it].role in roles }
        if (indices.isEmpty()) return null
        return indices.first()..indices.last()
    }

    /** The profile so far. Roles never captured are simply absent: forwarded as the pad reports. */
    fun finish(state: WizardState): SdlMapping = SdlMapping(state.captured)

    private fun toSource(
        step: WizardStep,
        result: CaptureResult,
    ): SdlSource? =
        when (result) {
            is CaptureResult.Button ->
                SdlJoystickIndex.buttonIndexOf(result.code, read.keys)?.let { SdlSource.Button(it) }
            is CaptureResult.AxisButton ->
                when {
                    result.code in ABS_HAT0X..ABS_HAT3Y && result.code in read.axes -> hat(result.code, result.sign)
                    else ->
                        SdlJoystickIndex.axisIndexOf(result.code, read.axes)?.let { axisSource(step, it, result.sign) }
                }
            is CaptureResult.Stick,
            is CaptureResult.Forwarded,
            is CaptureResult.Raw,
            is CaptureResult.Rest,
            is CaptureResult.Press,
            -> null
        }

    private fun axisSource(
        step: WizardStep,
        index: Int,
        pushed: Int,
    ): SdlSource {
        if (!step.role.isStick) return SdlSource.Axis(index, half = pushed)
        // The other end of a stick set alone (its first end skipped): pushing it is a push to the negative end.
        val sign = if (step.direction < 0) -1 else 1
        return SdlSource.Axis(index, inverted = pushed * sign < 0)
    }

    // SDL hat masks: 1 up, 2 right, 4 down, 8 left; evdev counts hat Y downward.
    private fun hat(
        code: Int,
        sign: Int,
    ): SdlSource.Hat {
        val offset = code - ABS_HAT0X
        val isY = offset % 2 == 1
        val mask =
            when {
                isY && sign < 0 -> 1
                isY -> 4
                sign < 0 -> 8
                else -> 2
            }
        return SdlSource.Hat(offset / 2, mask)
    }

    private companion object {
        const val NOT_REPORTED = "That control isn't one this controller reports here."
        const val ABS_HAT0X = 0x10
        const val ABS_HAT3Y = 0x17
        const val ABS_GAS = 0x09
        const val ABS_BRAKE = 0x0a
        val TRIGGER_ROLES = listOf(GamepadRole.LEFTTRIGGER, GamepadRole.RIGHTTRIGGER)
    }
}

/** The roles of one stick walk: both axes, then the click. Null when [role] is not a stick. */
internal fun stickWalkRoles(role: GamepadRole): Set<GamepadRole>? =
    when (role) {
        GamepadRole.LEFTSTICK, GamepadRole.LEFTX, GamepadRole.LEFTY ->
            setOf(GamepadRole.LEFTX, GamepadRole.LEFTY, GamepadRole.LEFTSTICK)
        GamepadRole.RIGHTSTICK, GamepadRole.RIGHTX, GamepadRole.RIGHTY ->
            setOf(GamepadRole.RIGHTX, GamepadRole.RIGHTY, GamepadRole.RIGHTSTICK)
        else -> null
    }
