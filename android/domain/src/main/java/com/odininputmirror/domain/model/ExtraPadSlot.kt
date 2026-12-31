package com.odininputmirror.domain.model

data class ExtraPadSlot(
    /** Player number: 2–4 for the uinput gamepad identity, or 1 for Controller 1 in [MirrorSeats]. */
    val slot: Int,
    val source: String,
    val sourceGuid: String? = null,
    /** Stable pad identity (uniq/MAC or USB serial). Preferred over [source] for reconnect matching. */
    val sourceStableId: String? = null,
    val hideNodes: List<String> = emptyList(),
)
