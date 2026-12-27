package com.odininputmirror.data

import com.odininputmirror.domain.model.ExtraPadSlot

internal fun encodeStartedExtraPads(pads: List<ExtraPadSlot>): String =
    pads.joinToString("\n") { pad ->
        "${pad.slot}\t${pad.source}\t${pad.hideNodes.joinToString(
            ",",
        )}\t${pad.sourceStableId.orEmpty()}\t${pad.sourceGuid.orEmpty()}"
    }

internal fun decodeStartedExtraPads(raw: String?): List<ExtraPadSlot> {
    if (raw.isNullOrBlank()) {
        return emptyList()
    }
    return raw
        .lineSequence()
        .mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 2) {
                return@mapNotNull null
            }
            val slot = parts[0].toIntOrNull() ?: return@mapNotNull null
            val source = parts[1]
            val hides =
                parts
                    .getOrNull(2)
                    ?.split(',')
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
            val stableId = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
            ExtraPadSlot(
                slot = slot,
                source = source,
                sourceGuid = parts.getOrNull(4)?.takeIf { it.isNotBlank() },
                sourceStableId = stableId,
                hideNodes = hides,
            )
        }.toList()
}
