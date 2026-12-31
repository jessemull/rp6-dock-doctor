package com.odininputmirror.ui.profile

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.RoleTarget

/** M1 or M2 when the button with evdev [code] presses one, as a pad's own paddle does. */
internal fun ControllerMeaning.rearTargetOfButton(code: Int): RoleTarget? =
    roleTargetOfButton(code)?.takeIf { it.role.isRearKey }

/** The extra move up, on top of the pad's usual one, on a handheld with M1 and M2. */
internal fun rearLift(rearKeys: Boolean): Dp = if (rearKeys) (-3).dp else 0.dp
