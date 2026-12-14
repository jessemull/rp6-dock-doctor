package com.odininputmirror.domain.model

/**
 * Pure helpers for the Settings pad-priority list (P2–P4 ordering).
 *
 * Saved ids stay first; any currently connected external pad missing from the saved list is
 * appended so the user can reorder it without losing it from the UI.
 */
object PadPriority {
    /** Merge saved priority with currently connected external stable ids. */
    fun mergeIds(saved: List<String>, connectedExternalStableIds: List<String>): List<String> {
        if (saved.isEmpty()) return connectedExternalStableIds.distinct()
        val seen = linkedSetOf<String>()
        saved.forEach { if (it.isNotBlank()) seen.add(it) }
        connectedExternalStableIds.forEach { if (it.isNotBlank()) seen.add(it) }
        return seen.toList()
    }

    /**
     * Move [id] by [delta] (−1 up / +1 down). Returns null when the id is absent or the move
     * would leave the list bounds.
     */
    fun move(ids: List<String>, id: String, delta: Int): List<String>? {
        val index = ids.indexOf(id)
        if (index < 0) return null
        val target = index + delta
        if (target !in ids.indices) return null
        return ids.toMutableList().also {
            val tmp = it[index]
            it[index] = it[target]
            it[target] = tmp
        }
    }
}
