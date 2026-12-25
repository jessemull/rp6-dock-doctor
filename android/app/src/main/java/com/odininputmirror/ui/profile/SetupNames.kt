package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.RoleTarget

/** The short mark a control carries on the pad. */
internal fun badgeFor(icon: SlotIcon): String =
    when (icon) {
        SlotIcon.LEFT_TRIGGER -> "L2"
        SlotIcon.LEFT_BUMPER -> "L1"
        SlotIcon.RIGHT_TRIGGER -> "R2"
        SlotIcon.RIGHT_BUMPER -> "R1"
        SlotIcon.VIEW -> "SEL"
        SlotIcon.MENU -> "START"
        SlotIcon.DPAD_UP -> "↑"
        SlotIcon.DPAD_DOWN -> "↓"
        SlotIcon.DPAD_LEFT -> "←"
        SlotIcon.DPAD_RIGHT -> "→"
        SlotIcon.LEFT_STICK_CLICK -> "L3"
        SlotIcon.RIGHT_STICK_CLICK -> "R3"
        else -> icon.name.take(1)
    }

/**
 * What was pressed, by the code the pad reported, written the way the tiles mark controls: the usual
 * gamepad names, an arrow for the D-pad and L or R with one for a stick, and the raw number for
 * anything else, since a pad's own labels are not knowable.
 */
internal fun pressedLabel(result: CaptureResult): String =
    when (result) {
        is CaptureResult.Button -> BUTTON_NAMES[result.code] ?: "Button ${result.code}"
        is CaptureResult.AxisButton -> axisName(result.code, result.sign)
        is CaptureResult.Stick -> axisName(result.axisX, result.signX)
        is CaptureResult.Forwarded -> "Code ${result.code}"
        is CaptureResult.Raw -> "Code ${result.code}"
        is CaptureResult.Press ->
            if (result.axis) {
                axisName(result.code, result.sign)
            } else {
                BUTTON_NAMES[result.code]
                    ?: "Button ${result.code}"
            }
    }

private val BUTTON_NAMES =
    mapOf(
        0x130 to "A",
        0x131 to "B",
        0x132 to "C",
        0x133 to "X",
        0x134 to "Y",
        0x135 to "Z",
        0x136 to "L1",
        0x137 to "R1",
        0x138 to "L2",
        0x139 to "R2",
        0x13a to "SEL",
        0x13b to "START",
        0x13c to "HOME",
        0x13d to "L3",
        0x13e to "R3",
        0x220 to "↑",
        0x221 to "↓",
        0x222 to "←",
        0x223 to "→",
    )

// evdev axis codes; hat and stick Y count downward, X rightward.
private fun axisName(
    code: Int,
    sign: Int,
): String {
    val horizontal = if (sign < 0) "←" else "→"
    val vertical = if (sign < 0) "↑" else "↓"
    return when (code) {
        0x00 -> "L$horizontal"
        0x01 -> "L$vertical"
        0x03 -> "R$horizontal"
        0x04 -> "R$vertical"
        0x02 -> "Z Axis"
        0x05 -> "RZ Axis"
        0x09 -> "R2"
        0x0a -> "L2"
        0x10 -> horizontal
        0x11 -> vertical
        else -> "Axis $code"
    }
}

@Composable
internal fun roleName(role: GamepadRole): String =
    stringResource(
        when (role) {
            GamepadRole.A -> R.string.controller_setup_name_a
            GamepadRole.B -> R.string.controller_setup_name_b
            GamepadRole.X -> R.string.controller_setup_name_x
            GamepadRole.Y -> R.string.controller_setup_name_y
            GamepadRole.BACK -> R.string.controller_setup_name_select
            GamepadRole.START -> R.string.controller_setup_name_start
            GamepadRole.LEFTSTICK -> R.string.controller_setup_name_left_stick_press
            GamepadRole.RIGHTSTICK -> R.string.controller_setup_name_right_stick_press
            GamepadRole.LEFTSHOULDER -> R.string.controller_setup_name_left_bumper
            GamepadRole.RIGHTSHOULDER -> R.string.controller_setup_name_right_bumper
            GamepadRole.LEFTTRIGGER -> R.string.controller_setup_name_left_trigger
            GamepadRole.RIGHTTRIGGER -> R.string.controller_setup_name_right_trigger
            GamepadRole.DPUP -> R.string.controller_setup_name_dpad_up
            GamepadRole.DPDOWN -> R.string.controller_setup_name_dpad_down
            GamepadRole.DPLEFT -> R.string.controller_setup_name_dpad_left
            GamepadRole.DPRIGHT -> R.string.controller_setup_name_dpad_right
            GamepadRole.LEFTX -> R.string.controller_setup_name_left_stick_right
            GamepadRole.LEFTY -> R.string.controller_setup_name_left_stick_down
            GamepadRole.RIGHTX -> R.string.controller_setup_name_right_stick_right
            GamepadRole.RIGHTY -> R.string.controller_setup_name_right_stick_down
        },
    )

/** A choice's name: a stick direction says which way; anything else is the control's name. */
@Composable
internal fun choiceName(target: RoleTarget): String {
    if (!target.role.isStick || target.direction == 0) return roleName(target.role)
    // Negative is left on a horizontal axis and up on a vertical one, as SDL reports them.
    val (negative, positive) =
        when (target.role) {
            GamepadRole.LEFTX ->
                R.string.controller_setup_name_left_stick_left to
                    R.string.controller_setup_name_left_stick_right
            GamepadRole.LEFTY ->
                R.string.controller_setup_name_left_stick_up to
                    R.string.controller_setup_name_left_stick_down
            GamepadRole.RIGHTX ->
                R.string.controller_setup_name_right_stick_left to
                    R.string.controller_setup_name_right_stick_right
            else -> R.string.controller_setup_name_right_stick_up to R.string.controller_setup_name_right_stick_down
        }
    return stringResource(if (target.direction < 0) negative else positive)
}

/** A whole stick, named by its press: Left Stick or Right Stick. */
@Composable
internal fun stickName(press: GamepadRole): String =
    stringResource(
        if (press ==
            GamepadRole.RIGHTSTICK
        ) {
            R.string.controller_setup_name_right_stick
        } else {
            R.string.controller_setup_name_left_stick
        },
    )

/** One part of a stick, short, under the stick's own name: Press, Up, Down, Left or Right. */
@Composable
internal fun stickPartName(part: RoleTarget): String {
    val horizontal = part.role == GamepadRole.LEFTX || part.role == GamepadRole.RIGHTX
    return stringResource(
        when {
            !part.role.isStick || part.direction == 0 -> R.string.controller_setup_stick_press
            horizontal && part.direction < 0 -> R.string.controller_setup_stick_left
            horizontal -> R.string.controller_setup_stick_right
            part.direction < 0 -> R.string.controller_setup_stick_up
            else -> R.string.controller_setup_stick_down
        },
    )
}
