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
    /** Redoing one control from the review: the next accepted press goes back to the review. */
    val redoing: Boolean = false,
) {
    val done: Boolean get() = index >= total

    /** False until something was pressed: a pre-fill skipped through is not worth saving. */
    val changed: Boolean get() = fresh.isNotEmpty()
}

data class WizardOutcome(
    val state: WizardState,
    val verdict: WizardVerdict,
    /** For a press refused because this session already set it for another role: that role. */
    val repeatOf: GamepadRole? = null,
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
    }

/** What a role is called when a press is refused because it already has it: as its tile is, face buttons by letter. */
private fun assignedName(role: GamepadRole): String =
    when (role) {
        GamepadRole.A, GamepadRole.B, GamepadRole.X, GamepadRole.Y -> roleLabel(role)
        GamepadRole.BACK -> "Select"
        GamepadRole.START -> "Start"
        GamepadRole.LEFTSTICK -> "Left Stick Press"
        GamepadRole.RIGHTSTICK -> "Right Stick Press"
        GamepadRole.LEFTSHOULDER -> "Left Bumper"
        GamepadRole.RIGHTSHOULDER -> "Right Bumper"
        GamepadRole.DPUP -> "D-Pad Up"
        GamepadRole.DPDOWN -> "D-Pad Down"
        GamepadRole.DPLEFT -> "D-Pad Left"
        GamepadRole.DPRIGHT -> "D-Pad Right"
        GamepadRole.LEFTX, GamepadRole.LEFTY -> "Left Stick"
        GamepadRole.RIGHTX, GamepadRole.RIGHTY -> "Right Stick"
        GamepadRole.LEFTTRIGGER -> "Left Trigger"
        GamepadRole.RIGHTTRIGGER -> "Right Trigger"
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
            val stick = if (role == GamepadRole.LEFTX || role == GamepadRole.LEFTY) "left" else "right"
            val horizontal = role == GamepadRole.LEFTX || role == GamepadRole.RIGHTX
            listOf(
                WizardStep(role, "Tilt the $stick stick ${if (horizontal) "right" else "down"}", positive.icon, 1),
                WizardStep(role, "Tilt the $stick stick ${if (horizontal) "left" else "up"}", negative.icon, -1),
            )
        } else {
            listOf(WizardStep(role, "Press ${roleLabel(role)}", roleSlots.first().icon))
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

    fun start(): WizardState =
        WizardState(
            captured = startFrom?.entries?.filterKeys { it in stepRoles }.orEmpty(),
            total = steps.size,
        )

    fun accept(
        state: WizardState,
        result: CaptureResult,
    ): WizardOutcome {
        val step = steps.getOrNull(state.index) ?: return WizardOutcome(state, WizardVerdict.IGNORED)
        // A stick step is a tilt: a click there is the stick's own button, which has a step of its own.
        if (step.role.isStick && result is CaptureResult.Button) {
            return WizardOutcome(
                state.copy(notice = "Tilt the stick for this one, without clicking it"),
                WizardVerdict.REFUSED,
            )
        }
        // The other end of an axis set this session only has to agree with it; it sets nothing new.
        if (step.direction < 0 && step.role in state.fresh) return confirmOtherEnd(state, step, result)
        val source =
            toSource(step, result)
                ?: return if (result is CaptureResult.Forwarded ||
                    result is CaptureResult.Raw ||
                    result is CaptureResult.Press ||
                    result is CaptureResult.Stick
                ) {
                    WizardOutcome(state, WizardVerdict.IGNORED)
                } else {
                    WizardOutcome(
                        state.copy(notice = "That control isn't one this controller reports here"),
                        WizardVerdict.REFUSED,
                    )
                }
        // A control pressed for another role in this session is refused: silently moving it would
        // leave a hole the user never sees. One only pre-filled from the profile is taken instead —
        // that pre-fill is exactly what the user is here to correct (two swapped buttons could
        // otherwise never be fixed, each refused for holding the other's control). Redoing from the
        // review takes it too: the role it leaves shows as not set there, one choice away.
        val owner =
            state.captured.entries.firstOrNull { (role, taken) -> role != step.role && sameControl(taken, source) }
        if (owner != null && owner.key in state.fresh && !state.redoing) {
            return WizardOutcome(
                state.copy(notice = "${assignedName(owner.key)} is already assigned."),
                WizardVerdict.REFUSED,
                owner.key,
            )
        }
        val captured = (if (owner != null) state.captured - owner.key else state.captured) + (step.role to source)
        val pressed = (if (owner != null) state.pressed - owner.key else state.pressed) + (step.role to result)
        return WizardOutcome(
            advance(state).copy(
                captured = captured,
                notice = null,
                fresh = (if (owner != null) state.fresh - owner.key else state.fresh) + step.role,
                pressed = pressed,
            ),
            WizardVerdict.ACCEPTED,
        )
    }

    private fun confirmOtherEnd(
        state: WizardState,
        step: WizardStep,
        result: CaptureResult,
    ): WizardOutcome {
        val press = result as? CaptureResult.AxisButton ?: return WizardOutcome(state, WizardVerdict.IGNORED)
        // Set on a hat, say: there is no axis to hold this end to.
        val axis =
            state.captured[step.role] as? SdlSource.Axis
                ?: return WizardOutcome(advance(state).copy(notice = null), WizardVerdict.ACCEPTED)
        // Inverted, the positive end was a push toward the axis's negative values, so this end is positive.
        val expected = if (axis.inverted) 1 else -1
        if (SdlJoystickIndex.axisIndexOf(press.code, read.axes) != axis.index || press.sign != expected) {
            return WizardOutcome(
                state.copy(notice = "That isn't the same stick tilted the other way. Tilt it ${otherWay(step)}."),
                WizardVerdict.REFUSED,
            )
        }
        return WizardOutcome(advance(state).copy(notice = null), WizardVerdict.ACCEPTED)
    }

    private fun otherWay(step: WizardStep): String =
        if (step.role == GamepadRole.LEFTX || step.role == GamepadRole.RIGHTX) "left" else "up"

    // Redoing from the review, a stick's other end is asked for too before going back there.
    private fun advance(state: WizardState): WizardState {
        val step = steps.getOrNull(state.index)
        val sameRoleNext = step != null && steps.getOrNull(state.index + 1)?.role == step.role
        return when {
            state.redoing && sameRoleNext -> state.copy(index = state.index + 1)
            state.redoing -> state.copy(index = steps.size, redoing = false)
            else -> state.copy(index = state.index + 1)
        }
    }

    fun skip(state: WizardState): WizardState =
        state.copy(
            index = if (state.redoing) steps.size else (state.index + 1).coerceAtMost(steps.size),
            notice = null,
            redoing = false,
        )

    fun back(state: WizardState): WizardState =
        state.copy(index = (state.index - 1).coerceAtLeast(0), notice = null, redoing = false)

    /** Ask for [role] again; with [fromReview], the press after it returns to the review. */
    fun redo(
        state: WizardState,
        role: GamepadRole,
        fromReview: Boolean,
    ): WizardState {
        val index = steps.indexOfFirst { it.role == role }
        if (index < 0) return state
        return state.copy(index = index, notice = null, redoing = fromReview)
    }

    /** The profile so far. Roles never captured are simply absent: forwarded as the pad reports. */
    fun finish(state: WizardState): SdlMapping = SdlMapping(state.captured)

    private fun toSource(
        step: WizardStep,
        result: CaptureResult,
    ): SdlSource? {
        val role = step.role
        // The other end of a stick set alone (its first end skipped): pushing it is a push to the negative end.
        val sign = if (step.direction < 0) -1 else 1
        return when (result) {
            is CaptureResult.Button ->
                SdlJoystickIndex.buttonIndexOf(result.code, read.keys)?.let { SdlSource.Button(it) }
            is CaptureResult.AxisButton ->
                when {
                    result.code in ABS_HAT0X..ABS_HAT3Y && result.code in read.axes -> hat(result.code, result.sign)
                    else ->
                        SdlJoystickIndex.axisIndexOf(result.code, read.axes)?.let { index ->
                            if (role.isStick) {
                                SdlSource.Axis(index, inverted = result.sign * sign < 0)
                            } else {
                                SdlSource.Axis(index, half = result.sign)
                            }
                        }
                }
            is CaptureResult.Stick, is CaptureResult.Forwarded, is CaptureResult.Raw, is CaptureResult.Press -> null
        }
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

    // A whole axis (a stick role) is one control whichever way it is pushed, and it covers both of
    // its halves. Two halves are two controls: a d-pad on -a1/+a1, or triggers sharing one axis.
    private fun sameControl(
        a: SdlSource,
        b: SdlSource,
    ): Boolean =
        when {
            a is SdlSource.Axis && b is SdlSource.Axis ->
                a.index == b.index && (a.half == 0 || b.half == 0 || a.half == b.half)
            else -> a == b
        }

    private companion object {
        const val ABS_HAT0X = 0x10
        const val ABS_HAT3Y = 0x17
    }
}
