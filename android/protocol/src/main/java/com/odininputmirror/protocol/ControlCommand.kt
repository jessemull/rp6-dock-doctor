package com.odininputmirror.protocol

/**
 * One line on the control fifo. The daemon ignores a line it does not recognise, so an app never
 * learns from the fifo whether a command landed.
 */
sealed class ControlCommand(
    val wire: String,
) {
    /** The bytes to write: one line, well under PIPE_BUF so the kernel delivers it whole. */
    val line: String get() = "$wire\n"

    /** Re-read the config file. */
    data object Reload : ControlCommand("reload")

    /** Stop forwarding and report the next button press (or trigger pull). */
    data object CaptureButton : ControlCommand("capture button")

    /** Stop forwarding and report the next two axes moved. */
    data object CaptureStick : ControlCommand("capture stick")

    /** Stop forwarding and report every control going down and coming back up. */
    data object CapturePress : ControlCommand("capture press")

    /** End the capture step and resume forwarding. */
    data object CaptureOff : ControlCommand("capture off")

    /** Echo forwarded events into the capture file. */
    data object MonitorOn : ControlCommand("monitor on")

    data object MonitorOff : ControlCommand("monitor off")

    /** Parsed and logged by the daemon; no EV_FF upload yet. */
    data class Rumble(
        val slot: Int,
        val strong: Int,
        val weak: Int,
        val durationMs: Int,
    ) : ControlCommand("rumble $slot $strong $weak $durationMs")

    /** Start a Player 2–4 Dock Pad for a pad that joined after launch; needs [Capability.ADD_EXTRA]. */
    data class AddExtra(
        val source: ExtraSource,
    ) : ControlCommand(
            buildList {
                add("add-extra")
                add(source.slot.toString())
                add(source.path)
                if (source.vendor != null && source.product != null) {
                    add("id")
                    add(hexId(source.vendor))
                    add(hexId(source.product))
                }
                if (!source.uniq.isNullOrBlank()) {
                    add("uniq")
                    add(source.uniq)
                }
                addAll(source.hideNodes)
            }.joinToString(" "),
        )

    /**
     * Open or close a capture step on Dock Pad [slot] (2–4); needs [Capability.SLOT_CAPTURE].
     * [want] is `button`, `stick`, `press` or `off`.
     */
    data class SlotCapture(
        val slot: Int,
        val want: String,
    ) : ControlCommand("slot-capture $slot $want")

    /** Echo what Dock Pad [slot] receives into the capture file, or stop; needs [Capability.SLOT_CAPTURE]. */
    data class SlotMonitor(
        val slot: Int,
        val on: Boolean,
    ) : ControlCommand("slot-monitor $slot ${if (on) "on" else "off"}")
}
