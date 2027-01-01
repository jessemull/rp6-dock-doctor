package com.odininputmirror.data

import android.content.SharedPreferences
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.isOwnVirtualDockPad

/**
 * Bluetooth pads this app has seen connected, by address and name, so a pad that is paired but turned
 * off can still be listed (and picked) on the Controllers page.
 *
 * Only a device that showed up as a gamepad is remembered, which is how a paired pair of earbuds is
 * kept out of the list. This never feeds the reconnect allowlist: that one stays limited to pads the
 * user put in a slot.
 */
class SeenPads(
    private val prefs: SharedPreferences,
) {
    /** Address (`AA:BB:CC:DD:EE:FF`) to the name the pad reported when last seen. */
    fun all(): Map<String, String> =
        prefs
            .getStringSet(KEY_PADS, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val at = entry.indexOf(SEPARATOR)
                if (at <= 0) return@mapNotNull null
                val mac = BondedGamepadReconnecter.normalizeMac(entry.substring(0, at)) ?: return@mapNotNull null
                mac to entry.substring(at + 1)
            }.toMap()

    /** Remember every Bluetooth pad among [devices]. A changed name replaces the old one. */
    @Synchronized
    fun noteConnected(devices: List<ControllerDevice>) {
        val now =
            devices
                .filter { !it.isInternal && it.name.isNotBlank() && !it.isOwnVirtualDockPad() }
                .mapNotNull { device ->
                    BondedGamepadReconnecter.macFromStableId(device.stableId)?.let { it to device.name }
                }.toMap()
        if (now.isEmpty()) return
        val known = all()
        if (known.entries.containsAll(now.entries)) return
        write(known + now)
    }

    /** Forget pads Android no longer has paired. */
    @Synchronized
    fun retainOnly(bonded: Set<String>) {
        val known = all()
        val kept = known.filterKeys { it in bonded }
        if (kept.size != known.size) write(kept)
    }

    /** Addresses seen paired while they held a slot: only those can be said to have been forgotten. */
    fun everBonded(): Set<String> = prefs.getStringSet(KEY_BONDED, emptySet()).orEmpty().toSet()

    @Synchronized
    fun noteBonded(macs: Set<String>) {
        val known = everBonded()
        if (known.containsAll(macs)) return
        prefs.edit().putStringSet(KEY_BONDED, HashSet(known + macs)).apply()
    }

    /** Forget that [macs] were ever paired. */
    @Synchronized
    fun forgetBonded(macs: Set<String>) {
        val known = everBonded()
        val kept = known - macs
        if (kept.size != known.size) prefs.edit().putStringSet(KEY_BONDED, HashSet(kept)).apply()
    }

    @Synchronized
    fun clear() {
        prefs
            .edit()
            .remove(KEY_PADS)
            .remove(KEY_BONDED)
            .apply()
    }

    private fun write(pads: Map<String, String>) {
        // A copy: SharedPreferences reuses the set it hands out and can drop a write to it.
        prefs.edit().putStringSet(KEY_PADS, pads.mapTo(HashSet()) { (mac, name) -> "$mac$SEPARATOR$name" }).apply()
    }

    companion object {
        const val PREFS = "seen_pads"
        private const val KEY_PADS = "pads"
        private const val KEY_BONDED = "ever_bonded"
        private const val SEPARATOR = '|'
    }
}
