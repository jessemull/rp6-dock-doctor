package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.faceScreenRole

/** The slot as the setup screen names it: a face button by the code it sends. */
internal fun MappingSlot.namedOnScreen(link: FaceLink): MappingSlot {
    val screen = link.screenOf(role)
    if (screen == role) return this
    val icon =
        when (screen) {
            GamepadRole.A -> SlotIcon.A
            GamepadRole.B -> SlotIcon.B
            GamepadRole.X -> SlotIcon.X
            GamepadRole.Y -> SlotIcon.Y
            else -> return this
        }
    return copy(label = screen.name, icon = icon)
}

internal fun setupMode(
    mapping: Boolean,
    testing: Boolean,
    presets: Boolean,
    picking: Boolean,
    stick: Boolean,
): SetupMode =
    when {
        mapping -> SetupMode.MAPPING
        testing -> SetupMode.TEST
        presets -> SetupMode.PRESETS
        picking -> SetupMode.PICKING
        stick -> SetupMode.STICK
        else -> SetupMode.BROWSE
    }

/** Face buttons by the code they send; anything else by the role that press currently fills. */
internal fun screenButtonRole(
    code: Int,
    meaning: ControllerMeaning?,
    link: FaceLink,
): GamepadRole? = faceScreenRole(code) ?: meaning?.roleOfButton(code)?.let(link::screenOf)

internal fun screenButtonTarget(
    code: Int,
    meaning: ControllerMeaning?,
    link: FaceLink,
): RoleTarget? = faceScreenRole(code)?.let(::RoleTarget) ?: meaning?.roleTargetOfButton(code)?.let(link::screenOf)

/** Remap rows, choices, and the open choice, named the way the setup screen names face buttons. */
internal fun RemapUiState.namedOnScreen(link: FaceLink): RemapUiState =
    copy(
        rows = rows.map(link::screenOf),
        choices = choices.map(link::screenOf),
        remaps = link.screenRemaps(remaps),
        picking = picking?.let(link::screenOf),
    )
