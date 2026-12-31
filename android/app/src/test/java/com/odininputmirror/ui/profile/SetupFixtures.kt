package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlSource
import com.odininputmirror.domain.profile.WizardState
import com.odininputmirror.domain.profile.remapChoices
import com.odininputmirror.domain.profile.wizardSteps

/** The Retroid Pocket 6 in landscape: 1920 x 1080 pixels at 369 dpi, the setup screen's bars hidden, in dark mode. */
internal const val RETROID_POCKET_6 = "w832dp-h468dp-land-night-369dpi"

/** A controller setup screen's inputs, as the view model would hand them over for a docked 8BitDo. */
internal object SetupFixtures {
    val slots = mappingSlots(DOCK_PAD_TRAITS)

    /** Controller 1 on a handheld with M1 and M2. */
    val rearSlots =
        mappingSlots(DOCK_PAD_TRAITS.copy(keys = DOCK_PAD_TRAITS.keys + setOf(0x132, 0x135), rearKeys = true))

    fun rearTest() = test().copy(slots = rearSlots)

    fun test(
        lit: Set<com.odininputmirror.domain.model.SlotIcon> = emptySet(),
        blocker: MappingBlocker? = null,
    ) = TestUiState(open = true, controllerName = "8BitDo N30 Pro 2", slots = slots, lit = lit, blocker = blocker)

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
        picking = picking?.let(::RoleTarget),
    )

    val steps = wizardSteps(slots)

    // What a pad reporting the usual codes sends for each step, in step order: each stick axis tilted
    // to its positive end and then its negative end, then the stick clicked.
    private fun stick(
        x: Int,
        y: Int,
        click: Int,
    ) = listOf(x to 1, x to -1, y to 1, y to -1).map { (code, sign) -> CaptureResult.AxisButton(code, sign) } +
        CaptureResult.Button(click)

    private val presses =
        listOf(0x130, 0x131, 0x133, 0x134, 0x136, 0x137, 0x138, 0x139, 0x220, 0x221, 0x222, 0x223, 0x13a, 0x13b)
            .map { CaptureResult.Button(it) } + stick(0x00, 0x01, 0x13d) + stick(0x03, 0x04, 0x13e)

    fun mapping(
        index: Int = 5,
        paused: Boolean = false,
        confirming: Boolean = false,
    ) = WizardUiState(
        open = true,
        controllerName = "8BitDo N30 Pro 2",
        steps = steps,
        wizard =
            WizardState(
                index = index,
                total = steps.size,
                fresh = steps.take(index).map { it.role }.toSet(),
                captured = steps.take(index).mapIndexed { i, step -> step.role to SdlSource.Button(i) }.toMap(),
                pressed = steps.take(index).zip(presses).associate { (step, press) -> step.role to press },
                stepPresses = steps.take(index).indices.associateWith { presses[it] },
            ),
        paused = paused,
        confirming = confirming,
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
