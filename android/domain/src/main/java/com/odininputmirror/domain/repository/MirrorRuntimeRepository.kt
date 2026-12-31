package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorStartRequest

interface MirrorRuntimeRepository {
    fun getRuntime(): MirrorRuntimeState

    fun saveStarted(
        request: MirrorStartRequest,
        startedAt: Long,
    )

    fun setExpectedRunning(expectedRunning: Boolean)

    /** The running daemon's Dock Pads after pads joined it without a restart. */
    fun saveStartedExtraPads(pads: List<ExtraPadSlot>)

    /** Who plays which seat after the running daemon's controllers moved. */
    fun saveSeats(seats: MirrorSeats)

    /** Forget everything about the last launch, as a reset does. */
    fun clear()
}
