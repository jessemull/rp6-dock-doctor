package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository

class StopMirrorUseCase(
    private val mirrorProcessRepository: MirrorProcessRepository,
    private val mirrorRuntimeRepository: MirrorRuntimeRepository,
) {
    operator fun invoke() {
        try {
            mirrorProcessRepository.stop()
        } finally {
            mirrorProcessRepository.clearProcessFiles()
            mirrorRuntimeRepository.setExpectedRunning(false)
        }
    }
}
