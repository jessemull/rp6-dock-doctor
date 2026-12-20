package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorStartRequest

interface MirrorRuntimeRepository {
    fun getRuntime(): MirrorRuntimeState

    fun saveStarted(
        request: MirrorStartRequest,
        startedAt: Long,
    )

    fun setExpectedRunning(expectedRunning: Boolean)

    /** Forget everything about the last launch, as a reset does. */
    fun clear()
}
