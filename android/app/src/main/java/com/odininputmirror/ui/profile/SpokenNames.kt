package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections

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
        ways.isNotEmpty() && (acts != RoleTarget(role) || ways.any { remaps.targetOf(it) != it }) ->
            stringResource(R.string.controller_setup_spoken_changed, control)
        ways.isEmpty() && acts != RoleTarget(role) ->
            stringResource(R.string.controller_setup_spoken_acts_as, control, choiceName(acts))
        else -> control
    }
}
