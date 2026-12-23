package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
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
