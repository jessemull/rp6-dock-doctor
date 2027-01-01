package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest

/** What to launch the daemon with. [playerOne] is null while Controller 1 is absent. */
internal fun requestFor(
    playerOne: ControllerDevice?,
    local: ControllerDevice,
    settings: MirrorSettings,
    extras: List<ExtraPadSlot>,
    builtInPlays: Boolean,
): MirrorStartRequest =
    when {
        playerOne == null -> padsOnlyRequest(local, settings, extras)
        builtInPlays -> pausedRequest(startRequest(playerOne, local, settings, extras), playerOne)
        else -> startRequest(playerOne, local, settings, extras)
    }

private fun startRequest(
    external: ControllerDevice,
    local: ControllerDevice,
    settings: MirrorSettings,
    extraPads: List<ExtraPadSlot>,
): MirrorStartRequest =
    MirrorStartRequest(
        source = external.path,
        target = local.path,
        sourceGuid = external.guid,
        targetGuid = local.guid,
        sourceStableId = external.stableId,
        homeAsBack = settings.homeAsBack,
        selectR1Home = settings.selectR1Home,
        virtualMouse = settings.virtualMouse,
        selectL1Back = settings.selectL1Back,
        nintendoLayout = local.nintendoLayout,
        // Hiding the external's framework-visible node is the mirror's default behaviour.
        hideNodes = listOfNotNull(external.hideNodePath),
        extraPads = extraPads,
        configGeneration = settings.configGeneration,
    )

/** The Retroid's controls play: [playing] with its Controller 1 held for the switch back. */
private fun pausedRequest(
    playing: MirrorStartRequest,
    external: ControllerDevice,
) = playing.copy(
    source = "",
    sourceGuid = null,
    sourceStableId = null,
    hideNodes = emptyList(),
    playerOne = false,
    pausedPlayerOne = external.toSeat(),
)

/** Players 2–4 while Controller 1 is absent. */
private fun padsOnlyRequest(
    local: ControllerDevice,
    settings: MirrorSettings,
    extras: List<ExtraPadSlot>,
) = MirrorStartRequest(
    source = "",
    target = local.path,
    homeAsBack = false,
    selectR1Home = false,
    targetGuid = local.guid,
    extraPads = extras,
    configGeneration = settings.configGeneration,
    playerOne = false,
)
