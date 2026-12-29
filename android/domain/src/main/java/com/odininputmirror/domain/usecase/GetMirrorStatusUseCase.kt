package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository

/** The one place a [MirrorStatus] is built, for the supervisor's publish and the screen's refresh. */
class GetMirrorStatusUseCase(
    private val mirrorProcessRepository: MirrorProcessRepository,
    private val mirrorSettingsRepository: MirrorSettingsRepository,
    private val mirrorRuntimeRepository: MirrorRuntimeRepository,
    private val dockStateRepository: DockStateRepository,
) {
    /**
     * [running] and [docked] are read when the caller has not just read them itself. [supervisor] is
     * the supervisor's own view: its own verdict when it publishes, the last published one otherwise.
     */
    operator fun invoke(
        running: Boolean? = null,
        docked: Boolean? = null,
        supervisor: SupervisorView? = null,
    ): MirrorStatus {
        val isRunning = running ?: mirrorProcessRepository.isRunning()
        val settings = mirrorSettingsRepository.getSettings()
        val runtime = mirrorRuntimeRepository.getRuntime()
        return MirrorStatus(
            running = isRunning,
            expectedRunning = runtime.expectedRunning,
            source = runtime.source,
            target = runtime.target,
            sourceGuid = runtime.sourceGuid,
            targetGuid = runtime.targetGuid,
            homeAsBack = settings.homeAsBack,
            comboHoldKillApp = settings.comboHoldKillApp,
            virtualMouse = settings.virtualMouse,
            selectL3Back = settings.selectL3Back,
            dockController = settings.dockController,
            docked = docked ?: dockStateRepository.isDockActive(),
            manualInternalGuid = settings.manualInternalGuid,
            manualInternalId = settings.manualInternalId,
            manualExternalGuid = settings.manualExternalGuid,
            manualExternalName = settings.manualExternalName,
            manualExternalId = settings.manualExternalId,
            favoriteExternalId = settings.favoriteExternalId,
            favoriteExternalName = settings.favoriteExternalName,
            controllerSlotIds = settings.controllerSlotIds,
            masterEnabled = settings.masterEnabled,
            settingsTooNew = !mirrorSettingsRepository.isSchemaSupported(),
            forwardedSources =
                if (isRunning) {
                    listOfNotNull(runtime.source?.ifEmpty { null }) + runtime.startedExtraPads.map { it.source }
                } else {
                    emptyList()
                },
            extraPads = if (isRunning) runtime.startedExtraPads else emptyList(),
            supervisor = supervisor,
        )
    }
}
