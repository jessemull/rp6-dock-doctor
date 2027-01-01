package com.odininputmirror.domain.fixtures

import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.withSeats
import com.odininputmirror.domain.repository.MirrorRuntimeRepository

/** In-memory [MirrorRuntimeRepository]; [state] is what a real store would have persisted. */
class FakeMirrorRuntimeRepository(
    var state: MirrorRuntimeState = MirrorRuntimeState(),
) : MirrorRuntimeRepository {
    override fun getRuntime(): MirrorRuntimeState = state

    override fun saveStarted(
        request: MirrorStartRequest,
        startedAt: Long,
    ) {
        state =
            MirrorRuntimeState(
                source = request.source.ifEmpty { null },
                target = request.target,
                sourceGuid = request.sourceGuid,
                sourceStableId = request.sourceStableId,
                targetGuid = request.targetGuid,
                expectedRunning = true,
                startedAt = startedAt,
                startedHideNodes = request.hideNodes,
                startedExtraPads = request.extraPads,
                pausedPlayerOne = request.pausedPlayerOne,
            )
    }

    override fun saveStartedExtraPads(pads: List<ExtraPadSlot>) {
        state = state.copy(startedExtraPads = pads)
    }

    override fun saveSeats(seats: MirrorSeats) {
        state = state.withSeats(seats)
    }

    override fun setExpectedRunning(expectedRunning: Boolean) {
        state = state.copy(expectedRunning = expectedRunning)
    }

    override fun clear() {
        state = MirrorRuntimeState()
    }
}
