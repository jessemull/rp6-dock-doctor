package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.WizardState
import com.odininputmirror.domain.profile.remapChoices
import com.odininputmirror.domain.profile.wizardSteps

/** A controller setup screen's inputs, as the view model would hand them over for a docked 8BitDo. */
internal object SetupFixtures {
    val slots = mappingSlots(DOCK_PAD_TRAITS)

    fun test(lit: Set<com.odininputmirror.domain.model.SlotIcon> = emptySet()) =
        TestUiState(open = true, controllerName = "8BitDo N30 Pro 2", slots = slots, lit = lit)

    val swapAB = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)))

    fun remap(
        remaps: Remaps = swapAB,
        picking: GamepadRole? = null,
    ) = RemapUiState(
        open = true,
        controllerName = "8BitDo N30 Pro 2",
        rows = slots.map { it.role }.filter { !it.isStick }.distinct(),
        choices = remapChoices(slots),
        remaps = remaps,
        picking = picking,
    )

    val steps = wizardSteps(slots)

    fun mapping(
        index: Int = 5,
        settling: Boolean = false,
    ) = WizardUiState(
        open = true,
        controllerName = "8BitDo N30 Pro 2",
        steps = steps,
        wizard =
            WizardState(
                index = index,
                total = steps.size,
                fresh = steps.take(index).map { it.role }.toSet(),
            ),
        secondsLeft = 6,
        settling = settling,
    )

    val actions =
        ControllerSetupActions(
            onMapAll = {},
            onCancelMapping = {},
            onPickRow = {},
            onPick = {},
            onCancelPick = {},
            onClearRemap = {},
            onPreset = {},
            onResetToDefault = {},
            onClose = {},
        )
}
