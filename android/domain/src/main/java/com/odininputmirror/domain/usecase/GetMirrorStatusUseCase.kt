package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.retainingPresentation
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository

class GetMirrorStatusUseCase(
    private val mirrorProcessRepository: MirrorProcessRepository,
    private val mirrorSettingsRepository: MirrorSettingsRepository,
    private val dockStateRepository: DockStateRepository,
) {
    /**
     * [published] is the supervisor's last snapshot, when the caller has one. Pad mode, slot lines,
     * and the hook log are filled from it so a refresh does not replace them with empty defaults.
     */
    operator fun invoke(published: MirrorStatus? = null): MirrorStatus {
        val running = mirrorProcessRepository.isRunning()
        val settings = mirrorSettingsRepository.getSettings()
        return MirrorStatus(
            running = running,
            expectedRunning = settings.expectedRunning,
            source = settings.source,
            target = settings.target,
            sourceGuid = settings.sourceGuid,
            targetGuid = settings.targetGuid,
            homeAsBack = settings.homeAsBack,
            comboHoldKillApp = settings.comboHoldKillApp,
            virtualMouse = settings.virtualMouse,
            autoMirrorEnabled = settings.autoMirrorEnabled,
            docked = dockStateRepository.isDockActive(),
            manualInternalGuid = settings.manualInternalGuid,
            manualExternalGuid = settings.manualExternalGuid,
            manualExternalName = settings.manualExternalName,
            manualExternalId = settings.manualExternalId,
            favoriteExternalId = settings.favoriteExternalId,
            favoriteExternalName = settings.favoriteExternalName,
            controllerSlotIds = settings.controllerSlotIds,
            masterEnabled = settings.masterEnabled,
        ).retainingPresentation(published)
    }
}
