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

    /** Start a Player 2–4 Dock Pad for a pad that joined after launch. */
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
                // The line is split on spaces, so a serial holding one cannot travel: the daemon
                // then checks the vendor and product alone.
                val uniq = sendableUniq(source.uniq)?.takeIf { value -> value.none { it.isWhitespace() } }
                if (uniq != null) {
                    add("uniq")
                    add(uniq)
                }
                addAll(source.hideNodes)
            }.joinToString(" "),
        )

    /**
     * Move the controllers the daemon holds between the seats they fill, pause or resume Player 1's,
     * and re-read the config file. Ignored when it asks for anything else.
     */
    data class Arrange(
        val seats: PlayerSeats,
    ) : ControlCommand("arrange ${seats.wire}")

    /** Open or close a capture step on Dock Pad [slot] (2–4). */
    data class SlotCapture(
        val slot: Int,
        val want: SlotCaptureWant,
    ) : ControlCommand("slot-capture $slot ${want.wire}")

    /** Echo what Dock Pad [slot] receives into the capture file, or stop. */
    data class SlotMonitor(
        val slot: Int,
        val on: Boolean,
    ) : ControlCommand("slot-monitor $slot ${if (on) "on" else "off"}")
}

/** What a Dock Pad's capture step listens for; [OFF] ends it. */
enum class SlotCaptureWant(
    val wire: String,
) {
    BUTTON("button"),
    STICK("stick"),
    PRESS("press"),
    OFF("off"),
}
