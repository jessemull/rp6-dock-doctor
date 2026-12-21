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
            (listOf("add-extra", source.slot.toString(), source.path) + source.hideNodes).joinToString(" "),
        )
}
