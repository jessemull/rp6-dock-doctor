package com.odininputmirror.data

import android.system.Os
import android.system.OsConstants
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class RootMirrorProcessRepository(
    private val mirrorSettingsRepository: MirrorSettingsRepository,
    private val files: InputMirrorFiles,
    private val shell: MirrorShell = UnavailableShell,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    // Grace uses the same monotonic clock [StartMirrorUseCase] stores in startedAt. Heartbeat
    // freshness stays on [nowMillis] because file mtimes are wall clock.
    private val monoNow: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val procRoot: File = File("/proc"),
    // Injected like the shell above: android.system.Os is a stub on the JVM, and this path deserves
    // to stay unit-testable.
    private val sendCommand: (File, String) -> Boolean = ::writeControlCommand,
) : MirrorProcessRepository {

    override fun isRunningBinaryCurrent(): Boolean =
        runCatching { files.isInstalledBinaryCurrent() }
            .onFailure {
                AppLog.w("RootMirrorProcess", "Could not check whether the installed daemon matches this build", it)
            }
            .getOrDefault(true)

    // Skip heal until this monotonic instant after a delivery failure or a heal that left the
    // hidden-state file in place.
    private var healBackoffUntilMs = 0L

    override fun start(request: MirrorStartRequest) {
        val binary = files.ensureBinaryInstalled()

        // Hand the daemon its config up front so a fresh start and a hot reload read the same
        // document. The command-line flags below stay as the fallback the daemon uses when the file
        // is missing or unreadable.
        //
        // The generation comes from the request, not from a fresh read of the settings: the flags
        // below were taken from the snapshot the decision was made on, and pairing them with a newer
        // generation would have the daemon acknowledge a toggle it never received.
        files.writeConfig(
            configJson(
                generation = request.configGeneration,
                homeAsBack = request.homeAsBack,
                comboHoldKillApp = request.comboHoldKillApp,
                virtualMouse = request.virtualMouse,
                mapping = request.mapping,
            ),
        )
        files.ensureControlFifo()

        val configArg = " --config-file ${files.configFile.absolutePath.shellQuote()}"
        val controlFifoArg = " --control-fifo ${files.controlFifo.absolutePath.shellQuote()}"
        val captureArg = " --capture-file ${files.captureFile.absolutePath.shellQuote()}"
        val homeAsBackArg = if (request.homeAsBack) " --home-as-back" else ""
        val comboHoldKillAppArg = if (request.comboHoldKillApp) " --combo-hold-kill-app" else ""
        val virtualMouseArg = if (request.virtualMouse) " --virtual-mouse" else ""
        val nintendoLayoutArg = if (request.nintendoLayout) " --nintendo-layout" else ""
        val hideNodeArgs = request.hideNodes.joinToString("") { " --hide-node ${it.shellQuote()}" }
        val extraPadArgs = request.extraPads.sortedBy { it.slot }.joinToString("") { pad ->
            buildString {
                append(" --extra-source ${pad.source.shellQuote()} --slot ${pad.slot}")
                pad.hideNodes.forEach { append(" --extra-hide-node ${it.shellQuote()}") }
            }
        }
        val hiddenStateArg = " --hidden-state-file ${files.hiddenStateFile.absolutePath.shellQuote()}"
        val pidFileArg = " --pid-file ${files.pidFile.absolutePath.shellQuote()}"
        val heartbeatFileArg = " --heartbeat-file ${files.heartbeatFile.absolutePath.shellQuote()}"
        // Foreground invocation only; launchDaemon backgrounds it appropriately per backend. The
        // binary writes (and chmods) its own pid/heartbeat files via --pid-file/--heartbeat-file,
        // so no `echo $! > pidfile` bookkeeping is needed here.
        //
        //
        // Its output is appended to the daemon log. The braces are what make that stick: the launcher
        // sends the whole line to /dev/null afterwards, and a redirect INSIDE the group is applied
        // after the group's own, so it wins for the daemon alone.
        val invocation =
            "nice -n -20 ${binary.absolutePath.shellQuote()} ${request.source.shellQuote()} ${request.target.shellQuote()}$homeAsBackArg$comboHoldKillAppArg$virtualMouseArg$nintendoLayoutArg$hideNodeArgs$extraPadArgs$hiddenStateArg$configArg$controlFifoArg$captureArg$pidFileArg$heartbeatFileArg"
        val launch = "{ $invocation >>${files.daemonLogFile.absolutePath.shellQuote()} 2>&1; }"
        files.prepareDaemonLog(
            "=== ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMillis()))} " +
                "start ${request.source} -> ${request.target}" +
                (if (request.hideNodes.isEmpty()) "" else " hide=${request.hideNodes.joinToString(",")}") +
                (if (request.nintendoLayout) " nintendo-layout" else "") +
                " ===",
        )

        // Kill any input_mirror that is not already mirroring THESE nodes, wait for it to exit,
        // then launch. The kill-and-wait runs synchronously (shell.read) so a later stop cannot
        // race a backgrounded guard; only the daemon itself is backgrounded via launchDaemon.
        // Matching is on argv source/target exactly — a substring would treat event1 as event10.
        //
        // CLEAR is printed only after pidof is empty. A daemon that survives SIGTERM is SIGKILL'd
        // (same escalation as stop). If it is still alive, or the read comes back empty because
        // PServer never delivered it, do not delete the heartbeat and do not launch: deleting the
        // heartbeat is the live daemon's signal to exit, and a second input_mirror would start
        // while the first still holds nodes.
        val guard = buildString {
            append("for p in \$(pidof input_mirror 2>/dev/null); do ")
            append("set -- \$(tr '\\0' ' ' < /proc/\$p/cmdline 2>/dev/null); ")
            append("[ \"\$2\" = ${request.source.shellQuote()} ] && ")
            append("[ \"\$3\" = ${request.target.shellQuote()} ] && echo KEEP && exit 0; ")
            append("kill -TERM \$p 2>/dev/null; ")
            append("done; ")
            append("i=0; while pidof input_mirror >/dev/null 2>&1 && [ \$i -lt 20 ]; do sleep 0.1; i=\$((i+1)); done; ")
            append("pids=\$(pidof input_mirror 2>/dev/null); ")
            append("if [ -n \"\$pids\" ]; then ")
            append("kill -KILL \$pids 2>/dev/null; ")
            append("i=0; while pidof input_mirror >/dev/null 2>&1 && [ \$i -lt 5 ]; do sleep 0.1; i=\$((i+1)); done; ")
            append("fi; ")
            append("if pidof input_mirror >/dev/null 2>&1; then echo BUSY; exit 0; fi; ")
            append("echo CLEAR")
        }
        val guardResult = shell.read(guard).trim()
        if (guardResult == "KEEP") {
            return
        }
        if (guardResult != "CLEAR") {
            throw IllegalStateException(
                "input_mirror is still running or the start guard failed; not launching another daemon",
            )
        }
        // Clear pid/heartbeat only on the path that really launches. Clearing before the guard
        // would delete the heartbeat of a daemon we decide to keep, and that daemon treats a
        // missing heartbeat as "owner told me to leave".
        if (!shell.exec(
                "rm -f ${files.pidFile.absolutePath.shellQuote()} ${files.heartbeatFile.absolutePath.shellQuote()}",
            )
        ) {
            AppLog.w("RootMirrorProcess", "Could not clear previous pid/heartbeat before launch")
        }
        if (!shell.launchDaemon(launch)) {
            throw IllegalStateException("PServer could not deliver the mirror launch command")
        }
    }

    // Restore any node a crashed/killed daemon left hidden (its /dev node unlinked but never
    // restored), so the external controller reappears and the supervisor can start a fresh mirror.
    // Cheap no-op when there's nothing to heal — only reaches PServer when the state file is present
    // and non-empty. Runs the daemon in its [--heal] mode, which restores and clears the file.
    override fun healOrphanedHideNodes() {
        val now = monoNow()
        if (now < healBackoffUntilMs) {
            return
        }
        val stateFile = files.hiddenStateFile
        if (!stateFile.exists() || stateFile.length() == 0L) {
            healBackoffUntilMs = 0L
            return
        }
        val binary = files.ensureBinaryInstalled()
        // Never heal while a daemon is alive. isRunning() judges liveness by heartbeat freshness, so
        // a mirror starved of CPU for a few seconds reads as dead — healing on that would recreate
        // the very node it still has hidden and hand the framework a duplicate pad mid-session. The
        // daemon restores its own nodes on exit, so a live one is never the orphan we are after.
        val delivered = shell.exec(
            "pidof input_mirror >/dev/null 2>&1 && exit 0; " +
                "${binary.absolutePath.shellQuote()} --heal --hidden-state-file ${stateFile.absolutePath.shellQuote()}"
        )
        if (!delivered) {
            AppLog.w("RootMirrorProcess", "Heal command was not delivered")
            healBackoffUntilMs = now + HEAL_BACKOFF_MS
            return
        }
        if (stateFile.exists() && stateFile.length() > 0L) {
            AppLog.w("RootMirrorProcess", "Heal left the hidden-state file in place; backing off")
            healBackoffUntilMs = now + HEAL_BACKOFF_MS
        } else {
            healBackoffUntilMs = 0L
        }
    }

    override fun stop() {
        if (!shell.exec(STOP_MIRROR_COMMAND)) {
            throw IllegalStateException("PServer could not deliver the mirror stop command")
        }
    }

    override fun isRunning(): Boolean {
        val settings = mirrorSettingsRepository.getSettings()
        // A negative span means startedAt is still in the future (reboot, or a wall-clock stamp
        // left by an older build). That is not a grace window.
        val sinceStart = monoNow() - settings.startedAt
        val startingGrace = settings.expectedRunning && sinceStart in 0 until STARTING_GRACE_MS
        if (isHeartbeatFresh()) {
            return true
        }
        if (!startingGrace) {
            return false
        }

        val pid = runCatching { files.pidFile.readText().trim().toIntOrNull() }.getOrNull()
            ?: return startingGrace
        val procDir = File(procRoot, pid.toString())
        if (!procDir.exists()) {
            return startingGrace
        }

        val state = readProcessState(pid)
        if (state == "Z") {
            files.pidFile.delete()
            mirrorSettingsRepository.setExpectedRunning(false)
            return false
        }

        return true
    }

    override fun clearProcessFiles() {
        files.clearProcessFiles()
    }

    // Write the document first, then poke: the daemon only re-reads on the poke, so the file is
    // always complete by the time it looks. Both halves stay clear of PServer — the app owns the
    // config and the fifo — which is what keeps a toggle off the serialized transaction queue.
    override fun applyLiveSettings(settings: MirrorSettings, mapping: ControllerMapping): Boolean {
        files.writeConfig(
            configJson(
                generation = settings.configGeneration,
                homeAsBack = settings.homeAsBack,
                comboHoldKillApp = settings.comboHoldKillApp,
                virtualMouse = settings.virtualMouse,
                mapping = mapping,
            ),
        )
        return sendCommand(files.ensureControlFifo(), RELOAD_COMMAND)
    }

    override fun beginCapture(kind: CaptureKind): Boolean {
        val command = when (kind) {
            CaptureKind.BUTTON -> CAPTURE_BUTTON_COMMAND
            CaptureKind.STICK -> CAPTURE_STICK_COMMAND
        }
        return sendCommand(files.ensureControlFifo(), command)
    }

    override fun endCapture(): Boolean = sendCommand(files.ensureControlFifo(), CAPTURE_OFF_COMMAND)

    override fun beginMonitor(): Boolean = sendCommand(files.ensureControlFifo(), MONITOR_ON_COMMAND)

    override fun endMonitor(): Boolean = sendCommand(files.ensureControlFifo(), MONITOR_OFF_COMMAND)

    override fun clearCaptures() {
        files.captureFile.delete()
    }

    override fun sendControlFifoCommand(command: String): Boolean =
        sendCommand(files.ensureControlFifo(), command.let { if (it.endsWith("\n")) it else "$it\n" })

    // The log is append-only and the caller carries the offset, so two presses in quick succession
    // both survive — which a single-value file the daemon rewrote would not manage.
    override fun readCaptures(offset: Long): CaptureRead {
        val file = files.captureFile
        val length = if (file.exists()) file.length() else 0L
        // A shorter file than we last read means it was cleared under us (a new wizard run); start
        // over rather than seeking past the end.
        val start = if (offset > length) 0L else offset
        if (length <= start) {
            return CaptureRead(offset = length)
        }

        val bytes = runCatching {
            file.inputStream().use { stream ->
                // position(), not skip(): skip is free to move fewer bytes than asked, and a short
                // one here would misalign this offset and every offset derived from it afterwards.
                stream.channel.position(start)
                stream.readBytes()
            }
        }.onFailure { AppLog.w("RootMirrorProcess", "Could not read the capture log", it) }
            .getOrNull() ?: return CaptureRead(offset = start)

        // Only whole lines: a line still being appended is picked up on the next read. The cut is
        // found in BYTES because that is what the offset counts — measuring the decoded string would
        // drift by one per multi-byte character the moment the log stopped being pure ASCII.
        val lastNewline = bytes.lastIndexOf('\n'.code.toByte())
        if (lastNewline < 0) {
            return CaptureRead(offset = start)
        }

        val results = bytes.decodeToString(0, lastNewline)
            .lineSequence()
            .mapNotNull { parseCaptureLine(it) }
            .toList()
        // Advanced even when nothing parsed, so a line this build doesn't understand is stepped over
        // rather than re-read forever.
        return CaptureRead(results = results, offset = start + lastNewline + 1)
    }

    override fun appliedConfigGeneration(): Long? {
        if (!isHeartbeatFresh()) {
            return null
        }
        return runCatching {
            files.heartbeatFile.useLines { lines ->
                lines.firstOrNull { it.startsWith(GENERATION_PREFIX) }
                    ?.removePrefix(GENERATION_PREFIX)
                    ?.trim()
                    ?.toLongOrNull()
            }
        }.getOrNull()
    }

    private fun isHeartbeatFresh(): Boolean {
        val heartbeatFile = files.heartbeatFile
        // An empty file means the daemon touched nothing yet (or never started); treat it as not
        // running rather than trusting a fresh mtime.
        if (!heartbeatFile.exists() || heartbeatFile.length() == 0L) {
            return false
        }
        val ageMs = nowMillis() - heartbeatFile.lastModified()
        // A future mtime (clock skew / bad write) is not "fresh" — treat it as stale.
        return ageMs in 0L..HEARTBEAT_STALE_MS
    }

    private fun readProcessState(pid: Int): String? {
        return runCatching {
            val stat = File(procRoot, "$pid/stat").readText()
            val stateStart = stat.lastIndexOf(") ") + 2
            stat.substring(stateStart).trim().split(Regex("\\s+")).firstOrNull()
        }.getOrNull()
    }
}

// One line of the daemon's capture log. Unknown verbs are ignored rather than treated as an error,
// so an older app talking to a newer daemon skips what it doesn't understand instead of failing.
internal fun parseCaptureLine(line: String): CaptureResult? {
    val parts = line.trim().split(' ').filter { it.isNotBlank() }
    return when {
        parts.size == 2 && parts[0] == "button" ->
            parts[1].toIntOrNull()?.let { CaptureResult.Button(it) }

        parts.size == 3 && parts[0] == "axis_button" -> {
            val code = parts[1].toIntOrNull()
            val sign = parts[2].toIntOrNull()
            if (code != null && sign != null) CaptureResult.AxisButton(code, sign) else null
        }

        parts.size == 5 && parts[0] == "stick" -> {
            val values = parts.drop(1).map { it.toIntOrNull() }
            if (values.any { it == null }) {
                null
            } else {
                CaptureResult.Stick(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
            }
        }

        parts.size == 4 && parts[0] == "out" -> {
            val values = parts.drop(1).map { it.toIntOrNull() }
            if (values.any { it == null }) null else CaptureResult.Forwarded(values[0]!!, values[1]!!, values[2]!!)
        }

        else -> null
    }
}

// An empty binding table is written out rather than omitted: the daemon rebuilds its table from
// whatever the document names, so leaving the key out clears the mapping instead of keeping it.
//
// Every value here is a boolean or a number the app itself produced, so there is nothing to escape
// and no reason to pull in a JSON library for four fields. The daemon reads it with a scanner of
// matching simplicity.
private fun configJson(
    generation: Long,
    homeAsBack: Boolean,
    comboHoldKillApp: Boolean,
    virtualMouse: Boolean,
    mapping: ControllerMapping,
): String = """
    {
      "generation": $generation,
      "home_as_back": $homeAsBack,
      "combo_hold_kill_app": $comboHoldKillApp,
      "virtual_mouse": $virtualMouse,
      "mapping": {
        "bindings": [${mapping.configBindingRows()}]
      }
    }
""".trimIndent()

/**
 * Ask the daemon to re-read its config.
 *
 * O_NONBLOCK is the load-bearing part: opening a fifo for writing normally blocks until a reader
 * shows up, so a daemon that has died would hang whoever toggled a switch, forever. Non-blocking
 * turns "nobody is listening" into an immediate failure, which is exactly the signal the caller
 * needs to fall back to a restart.
 */
private fun writeControlCommand(fifo: File, command: String): Boolean {
    val descriptor = runCatching {
        Os.open(fifo.absolutePath, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK, 0)
    }.onFailure { AppLog.w("RootMirrorProcess", "Could not open the control fifo", it) }
        .getOrNull() ?: return false

    return try {
        // Well under PIPE_BUF, so the kernel delivers it as one indivisible chunk and the daemon
        // never reads half a command.
        val payload = command.toByteArray()
        Os.write(descriptor, payload, 0, payload.size)
        true
    } catch (error: Exception) {
        AppLog.w("RootMirrorProcess", "Could not write the control command", error)
        false
    } finally {
        runCatching { Os.close(descriptor) }
            .onFailure { AppLog.w("RootMirrorProcess", "Could not close the control fifo", it) }
    }
}
