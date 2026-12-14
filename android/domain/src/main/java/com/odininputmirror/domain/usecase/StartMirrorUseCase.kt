package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository

class StartMirrorUseCase(
    private val mirrorProcessRepository: MirrorProcessRepository,
    private val mirrorSettingsRepository: MirrorSettingsRepository,
    // Production passes SystemClock.elapsedRealtime. [MirrorSettings.startedAt] is that monotonic
    // stamp; the repository's starting grace compares it to the same clock. The wall-clock default
    // is only for tests that check the recorded value.
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    operator fun invoke(request: MirrorStartRequest) {
        mirrorProcessRepository.start(request)
        mirrorSettingsRepository.saveStarted(request, nowMillis())
    }
}
