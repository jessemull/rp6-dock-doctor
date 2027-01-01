package com.odininputmirror.data

import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.protocol.Heartbeat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One plain-text file with everything needed to diagnose a report from hardware we do not have.
 *
 * Its main case is "my controller is not detected" on hardware that cannot be tried. That needs what the kernel sees (/proc/bus/input/devices), what Android sees (every input device, not
 * only the ones we kept, since the question is usually why one was dropped), what the app decided
 * from both, and what the daemon said when it ran. The firmware build, SELinux mode and privileged
 * service status say whether a firmware update is the cause; the daemon's state files, the extras
 * baselines, the bounce counters and the hook log say what is still applied. Each section is
 * gathered on its own and a failure in one is written into the report instead of losing the rest.
 *
 * Bluetooth addresses are masked before anything leaves the device: the report is meant to be pasted
 * into a public issue. See [maskAddresses].
 */
internal class DiagnosticsReport(
    private val shell: MirrorShell,
    private val files: InputMirrorFiles,
    private val settings: MirrorSettingsRepository,
    private val dock: DockStateRepository,
    private val process: MirrorProcessRepository,
    private val devices: InputDeviceRepository,
    private val extrasBaselines: () -> String?,
    private val bounceCounters: () -> String,
    /** The kernel's list as [devices] just read it, or empty when it has none. */
    private val kernelText: () -> String = { "" },
    private val uptimeNow: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    // The app's answer and the kernel's list come from one read, so they cannot disagree.
    fun build(appSummary: String): String {
        val report = devices.inOneRead { gather(appSummary) }
        return maskAddresses(maskChosenApps(report))
    }

    private fun gather(appSummary: String): String =
        buildString {
            line("RP6 Dock Doctor diagnostics")
            line("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            line(appSummary)
            section("Device") { deviceInfo() }
            section("Status") { status() }
            section("Daemon state") { daemonState() }
            section("Dock extras baselines") { extrasBaselines()?.trimEnd()?.ifBlank { null } ?: "(None saved)" }
            section("Bluetooth bounce") {
                val reconnect = if (settings.getSettings().bluetoothReconnect) "on" else "off"
                "Bluetooth Reconnect: $reconnect\n${bounceCounters()}"
            }
            section("Hook events since the app started") {
                HookEventLog.snapshot().joinToString("\n").ifBlank { "(None)" }
            }
            section("Controllers the app resolved") { resolvedControllers() }
            section("Android input devices") { androidInputDevices() }
            section("/proc/bus/input/devices") { procInputDevices() }
            section("Daemon output") { daemonLog() }
            section("App log") { AppLog.read().ifBlank { "(Empty)" } }
        }

    // Which apps someone chose says what is installed, which a public report has no use for. The
    // hook log names the apps it closed and reopened, including ones no longer chosen.
    private fun maskChosenApps(report: String): String {
        var warning = ""
        val chosen =
            runCatching { settings.getSettings().let { it.hookPackageNames + it.autoCloseAppNames } }
                .onFailure {
                    AppLog.w("DiagnosticsReport", "Could not read the chosen apps to mask them", it)
                    warning = "WARNING: chosen app names could not be masked. Check before sharing.\n"
                }.getOrDefault(emptyList())
        val named = warning + HOOK_APP.replace(report) { "${it.groupValues[1]} $APP_MASK" }
        return chosen
            .filter { it.isNotBlank() }
            .sortedByDescending { it.length }
            .fold(named) { text, app -> text.replace(app, APP_MASK) }
    }

    private fun deviceInfo(): String =
        buildString {
            line("Manufacturer: ${Build.MANUFACTURER}")
            line("Brand: ${Build.BRAND}")
            line("Model: ${Build.MODEL}")
            line("Device: ${Build.DEVICE}")
            line("Product: ${Build.PRODUCT}")
            line("Hardware: ${Build.HARDWARE}")
            line("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            line("Build: ${Build.DISPLAY}")
            line("Firmware (ro.build.display.id): ${privilegedProp("ro.build.display.id") ?: Build.DISPLAY}")
            line("Fingerprint: ${Build.FINGERPRINT}")
            line("SELinux: ${selinuxMode()}")
        }

    private fun privilegedProp(name: String): String? =
        if (shell.isAvailable) shell.readFirstLine("getprop $name").trim().ifBlank { null } else null

    // Through the privileged shell first: the app's own domain may not be allowed to read the node.
    private fun selinuxMode(): String {
        val viaShell = if (shell.isAvailable) shell.readFirstLine("getenforce").trim() else ""
        if (viaShell.isNotBlank()) return viaShell
        return runCatching {
            when (File("/sys/fs/selinux/enforce").readText().trim()) {
                "1" -> "Enforcing"
                "0" -> "Permissive"
                else -> "unknown"
            }
        }.getOrElse { "unknown (unreadable: $it)" }
    }

    private fun status(): String =
        buildString {
            line("Privileged service: ${shell.status}")
            line("Docked: ${runCatching { dock.isDockActive() }.getOrElse { "error: $it" }}")
            line("Forwarding running: ${runCatching { process.isRunning() }.getOrElse { "error: $it" }}")
            val current = settings.getSettings()
            line("Settings: ${current.copy(hookPackageNames = emptyList(), autoCloseAppNames = emptyList())}")
            line("Auto-Close apps: ${current.hookPackageNames.size} on, ${current.autoCloseAppNames.size} listed")
        }

    private fun resolvedControllers(): String {
        val resolved = devices.getConnectedControllers()
        if (resolved.isEmpty()) return "(None)"
        return resolved.joinToString("\n") { it.toString() }
    }

    // Every device, gamepad or not, kept or not: a pad the app ignored shows up here and nowhere
    // else, along with the sources and key/axis support that decided its fate.
    private fun androidInputDevices(): String =
        buildString {
            InputDevice.getDeviceIds().forEach { id ->
                val device = InputDevice.getDevice(id) ?: return@forEach
                val ids = "vendor=0x%04x product=0x%04x".format(device.vendorId, device.productId)
                val sources = "sources=0x%08x".format(device.sources)
                val external =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        " external=${device.isExternal}"
                    } else {
                        ""
                    }
                val flags = "virtual=${device.isVirtual} controllerNumber=${device.controllerNumber}$external"
                line("#$id \"${device.name}\" $ids $sources $flags")
                val axes =
                    device.motionRanges
                        .map { MotionEvent.axisToString(it.axis).removePrefix("AXIS_") }
                        .distinct()
                if (axes.isNotEmpty()) line("    axes: ${axes.joinToString(" ")}")
                val supported = device.hasKeys(*PROBE_KEYS.map { it.first }.toIntArray())
                val keys = PROBE_KEYS.filterIndexed { index, _ -> supported.getOrElse(index) { false } }
                if (keys.isNotEmpty()) line("    keys: ${keys.joinToString(" ") { it.second }}")
            }
        }

    private fun procInputDevices(): String {
        kernelText().ifBlank { null }?.let { return it.trimEnd() }
        // Through the privileged shell when there is one, since the app's own domain may not be
        // allowed to read it; directly otherwise, which is the only way on an unsupported device.
        val viaShell = if (shell.isAvailable) shell.read("cat /proc/bus/input/devices") else ""
        if (viaShell.isNotBlank()) return viaShell.trimEnd()
        return runCatching { File("/proc/bus/input/devices").readText().trimEnd() }
            .getOrElse { "(unreadable: $it)" }
    }

    private fun daemonState(): String =
        buildString {
            val heartbeat = files.heartbeatFile
            val read = if (heartbeat.exists()) runCatching { heartbeat.readText() } else null
            read?.onFailure { AppLog.w("DiagnosticsReport", "Could not read the heartbeat", it) }
            val text = read?.getOrNull()
            if (read?.isFailure == true) {
                line("Heartbeat: unreadable")
            } else {
                line(heartbeatSummary(text, text?.let(::heartbeatStamp)?.let { uptimeNow() - it }))
            }
            val hidden = files.hiddenStateFile
            val hiddenText =
                if (hidden.exists()) runCatching { hidden.readText() }.getOrElse { "(unreadable: $it)" } else ""
            line("Hidden nodes (${hidden.name}):")
            line(hiddenText.trimEnd().ifBlank { "(None)" })
        }

    private fun daemonLog(): String {
        val text =
            listOf(files.previousDaemonLogFile, files.daemonLogFile)
                .filter { it.exists() }
                .joinToString("") { file ->
                    runCatching { file.readText() }
                        .onFailure { AppLog.w("DiagnosticsReport", "Could not read ${file.name}", it) }
                        .getOrDefault("")
                }
        return text.trimEnd().ifBlank { "(empty: forwarding has not been started since logging began)" }
    }

    private inline fun StringBuilder.section(
        title: String,
        body: () -> String,
    ) {
        line("")
        line("===== $title =====")
        line(runCatching(body).getOrElse { "(could not collect: $it)" }.trimEnd())
    }

    private fun StringBuilder.line(text: String) {
        append(text).append('\n')
    }

    companion object {
        private val PROC_UNIQ = Regex("(?m)^U: Uniq=(.*)$")
        private val HOOK_APP = Regex("\\b(forceStop|launch) [A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
        private const val APP_MASK = "(app)"
        private val UNIQ = Regex("(?i)\\b(Uniq|Phys)=([^\\s#]+)")

        // stableId form printed in the resolved-controller and settings sections (`uniq/<serial>`).
        private val STABLE_UNIQ =
            Regex(
                "(?i)\\buniq/((?:[0-9a-f]{2}:){5}[0-9a-f]{2}|[^,\\n\\r)\\]}#\"]+?(?=[ \\t]+(?:[a-z]+=|uniq/|->|\\()|[ \\t]*(?:[,\\n\\r)\\]}#\"]|$)))",
            )

        internal fun heartbeatSummary(
            text: String?,
            ageMs: Long?,
        ): String {
            if (text == null || ageMs == null) return "Heartbeat: none"
            val beat = Heartbeat.decode(text)
            val age = if (ageMs < 0) "from before a restart" else "${ageMs / 1000}s old"
            return "Heartbeat: $age, generation ${beat.generation ?: "?"}, " +
                "protocol ${beat.protocol ?: "?"}, format ${beat.format ?: "?"}, " +
                "capabilities ${beat.capabilities.sorted().joinToString(" ").ifBlank { "(none)" }}"
        }

        /**
         * Replace MAC-shaped strings and USB/BT uniq values with irreversible short hashes so the
         * same controller still matches across lines without revealing the address or serial.
         *
         * A colon MAC is hashed once, whether it appears bare, as `Uniq=`/`Phys=`, or as `uniq/`.
         * Hashing the already-masked text would make the same address look like two controllers.
         *
         * A /proc serial containing spaces is replaced wherever it appears before the patterns, which
         * stop at whitespace, would leave its tail.
         */
        internal fun maskAddresses(text: String): String {
            fun token(raw: String): String = "#${LogSalt.shortHash(raw)}"
            val spaced =
                PROC_UNIQ
                    .findAll(text)
                    .map { it.groupValues[1].trim() }
                    .filter { value -> value.any { it.isWhitespace() } }
                    .distinct()
                    .toList()
            val whole = spaced.fold(text) { acc, value -> acc.replace(value, token(value), ignoreCase = true) }
            var out =
                UNIQ.replace(whole) { match ->
                    "${match.groupValues[1]}=${token(match.groupValues[2])}"
                }
            out =
                STABLE_UNIQ.replace(out) { match ->
                    "uniq/${token(match.groupValues[1])}"
                }
            out = LogSalt.ADDRESS.replace(out) { match -> token(match.value) }
            return out
        }

        private val PROBE_KEYS =
            listOf(
                KeyEvent.KEYCODE_BUTTON_A to "A",
                KeyEvent.KEYCODE_BUTTON_B to "B",
                KeyEvent.KEYCODE_BUTTON_X to "X",
                KeyEvent.KEYCODE_BUTTON_Y to "Y",
                KeyEvent.KEYCODE_BUTTON_L1 to "L1",
                KeyEvent.KEYCODE_BUTTON_R1 to "R1",
                KeyEvent.KEYCODE_BUTTON_L2 to "L2",
                KeyEvent.KEYCODE_BUTTON_R2 to "R2",
                KeyEvent.KEYCODE_BUTTON_THUMBL to "L3",
                KeyEvent.KEYCODE_BUTTON_THUMBR to "R3",
                KeyEvent.KEYCODE_BUTTON_START to "START",
                KeyEvent.KEYCODE_BUTTON_SELECT to "SELECT",
                KeyEvent.KEYCODE_BUTTON_MODE to "MODE",
                KeyEvent.KEYCODE_BUTTON_1 to "BTN1",
                KeyEvent.KEYCODE_BUTTON_2 to "BTN2",
                KeyEvent.KEYCODE_DPAD_UP to "DPAD_UP",
                KeyEvent.KEYCODE_BACK to "BACK",
            )
    }
}
