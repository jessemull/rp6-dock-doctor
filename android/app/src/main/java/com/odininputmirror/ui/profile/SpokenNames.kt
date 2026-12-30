package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections

/** Whether the remaps have a tile's control do something else. A stick's tile stands for each way too. */
internal fun Remaps.changes(role: GamepadRole): Boolean =
    targetOf(role) != RoleTarget(role) || stickDirections(role).any { targetOf(it) != it }

/** A tile's control by name, and whether the remaps have it do something else. */
@Composable
internal fun spokenControl(
    role: GamepadRole,
    remaps: Remaps,
): String {
    val ways = stickDirections(role)
    val control = if (ways.isEmpty()) roleName(role) else stickName(role)
    val acts = remaps.targetOf(role)
    return when {
        !remaps.changes(role) -> control
        ways.isNotEmpty() -> stringResource(R.string.controller_setup_spoken_changed, control)
        else -> stringResource(R.string.controller_setup_spoken_acts_as, control, choiceName(acts))
    }
}
