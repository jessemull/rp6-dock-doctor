package com.odininputmirror.domain.model

data class ExtraPadSlot(
    /** Player number 2–4 for the uinput gamepad identity. */
    val slot: Int,
    val source: String,
    val sourceGuid: String? = null,
    val hideNodes: List<String> = emptyList(),
)