package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.repository.MirrorSettingsRepository

class SetDockControllerUseCase(
    private val mirrorSettingsRepository: MirrorSettingsRepository,
) {
    operator fun invoke(choice: DockController) {
        mirrorSettingsRepository.setDockController(choice)
    }
}
