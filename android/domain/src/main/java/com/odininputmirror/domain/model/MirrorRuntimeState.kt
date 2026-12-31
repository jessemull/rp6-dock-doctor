package com.odininputmirror.domain.model

/**
 * What the app last launched, as opposed to what the user asked for ([MirrorSettings]). A start and a stop
 * write it, adding a Dock Pad to a running mirror or moving its controllers records the new seats, and Reset
 * clears it. Reading
 * status never changes it.
 */
data class MirrorRuntimeState(
    val source: String? = null,
    val target: String? = null,
    val sourceGuid: String? = null,
    val sourceStableId: String? = null,
    val targetGuid: String? = null,
    val expectedRunning: Boolean = false,
    // elapsedRealtime when this mirror was launched, not wall clock. Starting grace compares it to
    // a monotonic clock so a backward clock step cannot report the daemon alive with no heartbeat.
    // 0 means unset (no grace).
    val startedAt: Long = 0L,
    // The nodes the running mirror was told to hide. A mirror on the right pad but hiding the wrong
    // set (the firmware twinned or untwinned it meanwhile) still has to be restarted.
    val startedHideNodes: List<String> = emptyList(),
    // Extra player slots the running daemon was launched with (slot, source path, hide nodes).
    val startedExtraPads: List<ExtraPadSlot> = emptyList(),
    // Controller 1 while the daemon holds it but leaves it to Android; [source] is then null.
    val pausedPlayerOne: ExtraPadSlot? = null,
)
