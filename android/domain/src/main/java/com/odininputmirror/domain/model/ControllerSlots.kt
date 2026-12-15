package com.odininputmirror.domain.model

/**
 * Four player slots (P1–P4) as ordered [ControllerDevice.stableId] values.
 * Empty string = empty slot. After any slot is set, assignment is a hard allowlist.
 */
object ControllerSlots {
    const val COUNT = 4

    fun empty(): List<String> = List(COUNT) { "" }

    fun normalize(ids: List<String>?): List<String> {
        val out = MutableList(COUNT) { "" }
        if (ids == null) return out
        for (i in 0 until minOf(COUNT, ids.size)) {
            out[i] = ids[i].trim()
        }
        return out
    }

    /** True when the user has assigned at least one pad (setup / Controllers in use). */
    fun isConfigured(ids: List<String>): Boolean =
        normalize(ids).any { it.isNotBlank() }

    fun playerOneId(ids: List<String>): String? =
        normalize(ids)[0].takeIf { it.isNotBlank() }

    /** Stable ids for Dock Pad 2–4 (index 0 = player 2). */
    fun extraIds(ids: List<String>): List<String> =
        normalize(ids).drop(1)

    /**
     * One-time migration from Favorite (P1) + pad-priority (P2–P4).
     * Does not invent slots when both sources are empty.
     */
    fun migrateFromLegacy(favoriteId: String?, padPriorityIds: List<String>): List<String> {
        val slots = empty().toMutableList()
        if (!favoriteId.isNullOrBlank()) {
            slots[0] = favoriteId.trim()
        }
        var i = 1
        for (id in padPriorityIds) {
            if (i >= COUNT) break
            val trimmed = id.trim()
            if (trimmed.isBlank() || trimmed == slots[0]) continue
            if (slots.take(i).any { it == trimmed }) continue
            slots[i] = trimmed
            i++
        }
        return slots
    }

    /** Swap slot contents by index (−1 up / +1 down). Null if out of bounds. */
    fun move(ids: List<String>, index: Int, delta: Int): List<String>? {
        val slots = normalize(ids).toMutableList()
        val target = index + delta
        if (index !in slots.indices || target !in slots.indices) return null
        val tmp = slots[index]
        slots[index] = slots[target]
        slots[target] = tmp
        return slots
    }

    fun setSlot(ids: List<String>, index: Int, stableId: String?): List<String>? {
        if (index !in 0 until COUNT) return null
        val slots = normalize(ids).toMutableList()
        val value = stableId?.trim().orEmpty()
        if (value.isNotBlank()) {
            for (i in slots.indices) {
                if (i != index && slots[i] == value) slots[i] = ""
            }
        }
        slots[index] = value
        return slots
    }

    fun encode(ids: List<String>): String = normalize(ids).joinToString("\n")

    fun decode(raw: String?): List<String> {
        if (raw == null) return empty()
        // Always four lines after normalize; blank lines are empty slots.
        return normalize(raw.split('\n'))
    }
}
