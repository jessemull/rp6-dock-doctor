package com.odininputmirror.ui.profile

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget

/** Whether the controller being set up has M1 and M2, known before its controls are read. */
internal fun TestUiState.hasRearSlots(
    rearKeys: Boolean,
    player: Int,
): Boolean = if (slots.isEmpty()) rearKeys && player == 1 else slots.any { it.role.isRearKey }

/** These remaps as a controller sends them: without M1 and M2, a control remapped to one stays itself. */
internal fun Remaps.sentBy(hasRear: Boolean): Remaps =
    if (hasRear) {
        this
    } else {
        Remaps(map.filterValues { !it.role.isRearKey }, halves.filterValues { !it.role.isRearKey })
    }

/** M1 or M2 when the button with evdev [code] presses one, as a pad's own paddle does. */
internal fun ControllerMeaning.rearTargetOfButton(code: Int): RoleTarget? =
    roleTargetOfButton(code)?.takeIf { it.role.isRearKey }

/** How much lower the pad sits with M1 and M2, whose tiles close the ring under it. */
internal fun rearDrop(rearKeys: Boolean): Dp = if (rearKeys) (-3).dp else 0.dp
