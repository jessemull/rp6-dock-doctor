package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.isOwnVirtualDockPad
import com.odininputmirror.domain.usecase.deviceMatchesExtra

/**
 * Which of the Dock Pads the running daemon was asked for it still runs.
 *
 * The control fifo has no reply, and the heartbeat names the controller in each seat but not whether
 * its Dock Pad reached Android, so what was asked for is checked against the device list. The daemon
 * releases a slot for good when its pad goes away, so a pad that was once missing, or came back on
 * another node, is asked for again. A connected pad with no "Dock Pad N" was refused or released
 * between two ticks, and is asked for again up to [maxRetries] times.
 */
internal class ExtraPadWatch(
    private val maxRetries: Int = 3,
    private val warn: (String) -> Unit,
) {
    private val released = mutableSetOf<Int>()
    private val retries = mutableMapOf<Int, Int>()

    /** A fresh daemon: nothing is known about its slots yet. */
    fun reset() {
        released.clear()
        retries.clear()
    }

    /** [pads] were just asked for. */
    fun onRequested(pads: List<ExtraPadSlot>) {
        pads.forEach { released.remove(it.slot) }
    }

    /** The slots of [started] the daemon still runs, as far as [devices] shows. */
    fun running(
        started: List<ExtraPadSlot>,
        devices: List<ControllerDevice>,
    ): List<ExtraPadSlot> {
        // A list without the built-in pad is not one to judge a disconnect by.
        if (devices.none { it.isInternal }) return started
        return started.filter { slot -> isRunning(slot, devices) }
    }

    private fun isRunning(
        slot: ExtraPadSlot,
        devices: List<ControllerDevice>,
    ): Boolean {
        val present = devices.any { it.path == slot.source && deviceMatchesExtra(it, slot) }
        if (!present) {
            released += slot.slot
            retries.remove(slot.slot)
        }
        if (slot.slot in released) return false
        val name = "Dock Pad ${slot.slot}"
        if (devices.any { it.isOwnVirtualDockPad() && it.name.equals(name, ignoreCase = true) }) {
            retries.remove(slot.slot)
            return true
        }
        val tried = retries.getOrDefault(slot.slot, 0)
        if (tried > maxRetries) return true
        retries[slot.slot] = tried + 1
        if (tried == maxRetries) {
            warn("$name has not appeared after $maxRetries retries; no longer asking the daemon for it")
            return true
        }
        return false
    }
}
