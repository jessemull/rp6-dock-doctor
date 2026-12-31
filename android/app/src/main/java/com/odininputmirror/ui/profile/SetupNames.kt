package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections

/** The short mark a control carries on the pad. */
internal fun badgeFor(icon: SlotIcon): String =
    when (icon) {
        SlotIcon.LEFT_TRIGGER -> "L2"
        SlotIcon.LEFT_BUMPER -> "L1"
        SlotIcon.RIGHT_TRIGGER -> "R2"
        SlotIcon.RIGHT_BUMPER -> "R1"
        SlotIcon.VIEW -> "SEL"
        SlotIcon.MENU -> "START"
        SlotIcon.M1 -> "M1"
        SlotIcon.M2 -> "M2"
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
@Composable
internal fun pressedLabel(result: CaptureResult): String =
    when (result) {
        is CaptureResult.Button ->
            BUTTON_NAMES[result.code] ?: stringResource(R.string.controller_setup_code_button, result.code)
        is CaptureResult.AxisButton -> axisName(result.code, result.sign)
        is CaptureResult.Stick -> axisName(result.axisX, result.signX)
        is CaptureResult.Forwarded -> stringResource(R.string.controller_setup_code_code, result.code)
        is CaptureResult.Raw -> stringResource(R.string.controller_setup_code_code, result.code)
        is CaptureResult.Rest -> stringResource(R.string.controller_setup_code_code, result.code)
        is CaptureResult.Press ->
            if (result.axis) {
                axisName(result.code, result.sign)
            } else {
                BUTTON_NAMES[result.code] ?: stringResource(R.string.controller_setup_code_button, result.code)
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
@Composable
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
        0x02 -> stringResource(R.string.controller_setup_code_z_axis)
        0x05 -> stringResource(R.string.controller_setup_code_rz_axis)
        0x09 -> "R2"
        0x0a -> "L2"
        0x10 -> horizontal
        0x11 -> vertical
        else -> stringResource(R.string.controller_setup_code_axis, code)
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
            GamepadRole.M1 -> R.string.controller_setup_name_m1
            GamepadRole.M2 -> R.string.controller_setup_name_m2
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
            GamepadRole.SYSTEM_HOME -> R.string.controller_setup_name_home
            GamepadRole.SYSTEM_BACK -> R.string.controller_setup_name_back
        },
    )

/** The long name of what was pressed, the same wording the tiles use when nothing is remapped. */
@Composable
internal fun pressedName(
    result: CaptureResult,
    meaning: ControllerMeaning?,
): String {
    // Some controllers report a trigger on an axis only their profile can name.
    val target = pressedTarget(result, meaning) ?: return pressedLabel(result)
    return choiceName(target)
}

private fun pressedTarget(
    result: CaptureResult,
    meaning: ControllerMeaning?,
): RoleTarget? =
    when (result) {
        is CaptureResult.Button -> standardTarget(result.code, null) ?: meaning?.rearTargetOfButton(result.code)
        is CaptureResult.AxisButton ->
            standardTarget(result.code, result.sign) ?: meaning?.roleTargetOfAxis(result.code, result.sign)
        is CaptureResult.Press ->
            standardTarget(result.code, result.sign.takeIf { result.axis })
                ?: if (result.axis) {
                    meaning?.roleTargetOfAxis(result.code, result.sign)
                } else {
                    meaning?.rearTargetOfButton(result.code)
                }
        else -> null
    }

/**
 * What an evdev control is on a usual gamepad: a button when [sign] is null, else the half of an axis.
 * Z and RZ are absent, because kernel and HID pads disagree about what they are.
 */
internal fun standardTarget(
    code: Int,
    sign: Int?,
): RoleTarget? {
    if (sign == null) return buttonTarget(code)
    val role =
        when (code) {
            0x00 -> GamepadRole.LEFTX
            0x01 -> GamepadRole.LEFTY
            0x03 -> GamepadRole.RIGHTX
            0x04 -> GamepadRole.RIGHTY
            0x09 -> GamepadRole.RIGHTTRIGGER
            0x0a -> GamepadRole.LEFTTRIGGER
            0x10 -> if (sign < 0) GamepadRole.DPLEFT else GamepadRole.DPRIGHT
            0x11 -> if (sign < 0) GamepadRole.DPUP else GamepadRole.DPDOWN
            else -> return null
        }
    return RoleTarget(role, if (role.isStick) sign else 0)
}

private fun buttonTarget(code: Int): RoleTarget? =
    when (code) {
        0x130 -> RoleTarget(GamepadRole.A)
        0x131 -> RoleTarget(GamepadRole.B)
        0x133 -> RoleTarget(GamepadRole.X)
        0x134 -> RoleTarget(GamepadRole.Y)
        0x136 -> RoleTarget(GamepadRole.LEFTSHOULDER)
        0x137 -> RoleTarget(GamepadRole.RIGHTSHOULDER)
        0x138 -> RoleTarget(GamepadRole.LEFTTRIGGER)
        0x139 -> RoleTarget(GamepadRole.RIGHTTRIGGER)
        0x13a -> RoleTarget(GamepadRole.BACK)
        0x13b -> RoleTarget(GamepadRole.START)
        0x13d -> RoleTarget(GamepadRole.LEFTSTICK)
        0x13e -> RoleTarget(GamepadRole.RIGHTSTICK)
        0x220 -> RoleTarget(GamepadRole.DPUP)
        0x221 -> RoleTarget(GamepadRole.DPDOWN)
        0x222 -> RoleTarget(GamepadRole.DPLEFT)
        0x223 -> RoleTarget(GamepadRole.DPRIGHT)
        else -> null
    }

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

/** The usual controls, dimmed, while the pad is still being read. */
@Composable
internal fun loadingTiles(
    remaps: Remaps,
    /** The controller being read is one that has M1 and M2. */
    rear: Boolean,
): List<CalloutTile> =
    (LEFT_TILES + RIGHT_TILES + BOTTOM_TILES.filter { rear }).distinct().map { icon ->
        val role = icon.role
        val ways = stickDirections(role)
        val wholeStick = ways.isNotEmpty()
        val acts = remaps.targetOf(role)
        val remapped = remaps.changes(role)
        CalloutTile(
            icon = icon,
            badge = badgeFor(icon),
            text =
                when {
                    wholeStick -> stickName(role)
                    remapped -> choiceName(acts)
                    else -> roleName(role)
                },
            look = TileLook.DIM,
            stick = wholeStick,
            spoken = spokenControl(role, remaps),
        )
    }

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
