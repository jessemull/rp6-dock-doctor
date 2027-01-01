package com.odininputmirror.data

import android.system.Os
import android.system.OsConstants
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.DaemonSeats
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.protocol.ControlCommand
import com.odininputmirror.protocol.DaemonConfig
import com.odininputmirror.protocol.DaemonHeal
import com.odininputmirror.protocol.DaemonLaunch
import com.odininputmirror.protocol.DaemonPadsOnly
import com.odininputmirror.protocol.ExtraSource
import com.odininputmirror.protocol.Heartbeat
import com.odininputmirror.protocol.PlayerSeats
import com.odininputmirror.protocol.SlotCaptureWant
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class RootMirrorProcessRepository(
    private val mirrorRuntimeRepository: MirrorRuntimeRepository,
    private val files: InputMirrorFiles,
    // Each /dev/input node's own unique string, from /proc/bus/input/devices.
    private val nodeUniqs: () -> Map<String, String>,
    private val shell: MirrorShell = UnavailableShell,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    // Grace uses the same monotonic clock [StartMirrorUseCase] stores in startedAt.
    private val monoNow: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    // The clock the daemon stamps its heartbeat with, which stops in deep sleep.
    private val uptimeNow: () -> Long = { android.os.SystemClock.uptimeMillis() },
    private val procRoot: File = File("/proc"),
    // Injected like the shell above: android.system.Os is a stub on the JVM, and this path deserves
    // to stay unit-testable.
    private val sendCommand: (File, String) -> Boolean = ::writeControlCommand,
) : MirrorProcessRepository {
    override fun isRunningBinaryCurrent(): Boolean =
        runCatching { files.isInstalledBinaryCurrent() }
            .onFailure {
                AppLog.w("RootMirrorProcess", "Could not check whether the installed daemon matches this build", it)
            }.getOrDefault(false)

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
            daemonConfig(
                generation = request.configGeneration,
                homeAsBack = request.homeAsBack,
                selectR1Home = request.selectR1Home,
                virtualMouse = request.virtualMouse,
                selectL1Back = request.selectL1Back,
                mapping = request.mapping,
                extraMappings = request.extraMappings,
            ).encode(),
        )
        files.ensureControlFifo()

        val uniqs = readNodeUniqs()
        val extraSources = toExtraSources(request.extraPads, uniqs)
        val argv =
            if (!request.playerOne && request.pausedPlayerOne == null) {
                DaemonPadsOnly(
                    target = request.target,
                    hiddenStateFile = files.hiddenStateFile.absolutePath,
                    configFile = files.configFile.absolutePath,
                    captureFile = files.captureFile.absolutePath,
                    controlFifo = files.controlFifo.absolutePath,
                    pidFile = files.pidFile.absolutePath,
                    heartbeatFile = files.heartbeatFile.absolutePath,
                    extraSources = extraSources,
                ).argv()
            } else {
                launchArgs(request, extraSources, uniqs)
            }

        // Foreground invocation only; launchDaemon backgrounds it appropriately per backend. The
        // binary writes (and chmods) its own pid/heartbeat files via --pid-file/--heartbeat-file,
        // so no `echo $! > pidfile` bookkeeping is needed here.
        //
        // Its output is appended to the daemon log. The braces are what make that stick: the launcher
        // sends the whole line to /dev/null afterwards, and a redirect INSIDE the group is applied
        // after the group's own, so it wins for the daemon alone.
        val invocation =
            (listOf("nice", "-n", "-20") + shellCommand(binary, argv))
                .joinToString(" ")
        val launch = "{ $invocation >>${files.daemonLogFile.absolutePath.shellQuote()} 2>&1; }"
        files.prepareDaemonLog(
            "=== ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMillis()))} " +
                when {
                    request.playerOne -> "start ${request.source} -> ${request.target}"
                    request.pausedPlayerOne == null -> "start Players 2-4 only"
                    else -> "start Players 2-4 with ${request.pausedPlayerOne?.source} paused"
                } +
                (if (request.hideNodes.isEmpty()) "" else " hide=${request.hideNodes.joinToString(",")}") +
                (if (request.nintendoLayout) " nintendo-layout" else "") +
                " ===",
        )

        // Confirm that no input_mirror is left via a short first-line binder reply, and stop one unless
        // that is certain. Use a short exec and a one-token reply: this service can lose a longer
        // file-staged read or a long inlined script. Relaunching the same nodes only causes a brief pad
        // flicker.
        var guardResult = shell.readFirstLine(daemonBusyProbe(binary)).trim()
        if (guardResult != "CLEAR") {
            shell.exec(stopMirrorCommand(binary))
            guardResult = shell.readFirstLine(daemonBusyProbe(binary)).trim()
        }
        if (guardResult != "CLEAR") {
            AppLog.w(
                "RootMirrorProcess",
                "Start guard reply was \"$guardResult\" (want CLEAR); not launching",
            )
            error("input_mirror is still running or the start guard failed; not launching another daemon")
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
        if (!shell.launchDaemon(launch, binary)) {
            error("PServer could not deliver the mirror launch command")
        }
    }

    // Restore any node a crashed/killed daemon left hidden (its /dev node unlinked but never
    // restored), so the external controller reappears and the supervisor can start a fresh mirror.
    // Cheap no-op when there's nothing to heal — only reaches PServer when the state file is present
    // and non-empty. Runs the daemon in its [--heal] mode, which restores and clears the file.
    override fun healOrphanedHideNodes() {
        if (monoNow() < healBackoffUntilMs) {
            return
        }
        healNow()
    }

    /**
     * Heal regardless of the backoff, for Turn Off and Reset. True when the hidden-state file is empty
     * afterwards and the daemon set no copy of it aside, the only evidence the nodes are back.
     */
    fun healNow(): Boolean {
        val now = monoNow()
        val stateFile = files.hiddenStateFile
        if (!stateFile.exists() || stateFile.length() == 0L) {
            healBackoffUntilMs = 0L
            return true
        }
        val binary = files.ensureBinaryInstalled()
        // Never heal while a daemon is alive. isRunning() judges liveness by heartbeat freshness, so
        // a mirror starved of CPU for a few seconds reads as dead — healing on that would recreate
        // the very node it still has hidden and hand the framework a duplicate pad mid-session. The
        // daemon restores its own nodes on exit, so a live one is never the orphan we are after.
        files.ensureDaemonLog()
        val keptBefore = keptStateCopies(stateFile)
        val delivered =
            shell.exec(
                "${ownDaemonPids(binary)}; [ -n \"\$pids\" ] && exit 0; " +
                    shellCommand(binary, DaemonHeal(stateFile.absolutePath).argv()).joinToString(" ") +
                    " >>${files.daemonLogFile.absolutePath.shellQuote()} 2>&1",
            )
        if (!delivered) {
            AppLog.w("RootMirrorProcess", "Heal command was not delivered")
            healBackoffUntilMs = now + HEAL_BACKOFF_MS
            return false
        }
        if (stateFile.exists() && stateFile.length() > 0L) {
            AppLog.w("RootMirrorProcess", "Heal left the hidden-state file in place; backing off")
            healBackoffUntilMs = now + HEAL_BACKOFF_MS
            return false
        }
        healBackoffUntilMs = 0L
        // A state file the daemon could not act on is renamed, not emptied: its nodes are not restored.
        if ((keptStateCopies(stateFile) - keptBefore).isNotEmpty()) {
            AppLog.w("RootMirrorProcess", "Heal set the hidden-state file aside; some nodes may still be hidden")
            return false
        }
        return true
    }

    private fun keptStateCopies(stateFile: File): Set<String> =
        stateFile.parentFile
            ?.list()
            .orEmpty()
            .filter { it.startsWith("${stateFile.name}.corrupt-") || it.startsWith("${stateFile.name}.future-") }
            .toSet()

    override fun stop() {
        if (!shell.exec(stopMirrorCommand(files.installedBinary))) {
            error("PServer could not deliver the mirror stop command")
        }
    }

    /** True when none of this app's daemons is left. A failed read counts as one still running. */
    fun isDaemonGone(): Boolean = shell.readFirstLine(daemonBusyProbe(files.installedBinary)).trim() == "CLEAR"

    override fun isRunning(): Boolean {
        val runtime = mirrorRuntimeRepository.getRuntime()
        // A negative span means startedAt is still in the future (reboot, or a wall-clock stamp
        // left by an older build). That is not a grace window.
        val sinceStart = monoNow() - runtime.startedAt
        val startingGrace = runtime.expectedRunning && sinceStart in 0 until STARTING_GRACE_MS
        if (isHeartbeatFresh()) {
            return true
        }
        if (!startingGrace) {
            return false
        }

        // A pid or heartbeat that cannot be read counts as not written yet.
        val pid =
            runCatching {
                files.pidFile
                    .readText()
                    .trim()
                    .toIntOrNull()
            }.getOrNull()
                ?: return startingGrace
        val procDir = File(procRoot, pid.toString())
        if (!procDir.exists()) {
            return startingGrace
        }

        val state = readProcessState(pid)
        // A status read records nothing: the supervisor's next decision sees a dead mirror and acts.
        if (state == "Z") {
            files.pidFile.delete()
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
    override fun applyLiveSettings(
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping>,
    ): Boolean {
        writeLiveConfig(settings, mapping, extraMappings)
        return send(ControlCommand.Reload)
    }

    // The daemon re-reads the config as it moves the controllers, so there is no separate reload: one
    // would run the new tables on the old seats.
    override fun arrange(
        seats: MirrorSeats,
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping>,
    ): Boolean {
        writeLiveConfig(settings, mapping, extraMappings)
        val paths = List(PlayerSeats.PLAYERS) { index -> seats.pads.firstOrNull { it.slot == index + 1 }?.source }
        return send(ControlCommand.Arrange(PlayerSeats(paths, seats.playerOnePaused)))
    }

    override fun daemonSeats(): DaemonSeats? =
        freshHeartbeat()?.players?.let { DaemonSeats(it.paths, it.playerOnePaused) }

    private fun writeLiveConfig(
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping>,
    ) {
        files.writeConfig(
            daemonConfig(
                generation = settings.configGeneration,
                homeAsBack = settings.homeAsBack,
                selectR1Home = settings.selectR1Home,
                virtualMouse = settings.virtualMouse,
                selectL1Back = settings.selectL1Back,
                mapping = mapping,
                extraMappings = extraMappings,
            ).encode(),
        )
    }

    // The daemon stops forwarding while a capture step is open — pressing A to map it must not also
    // press A in whatever is on screen — and closes the step on its own after 30s, so a wizard that
    // crashed cannot leave the controller mute.
    override fun beginCapture(
        kind: CaptureKind,
        player: Int,
    ): Boolean =
        send(
            when {
                player > 1 -> ControlCommand.SlotCapture(player, slotWant(kind))
                kind == CaptureKind.BUTTON -> ControlCommand.CaptureButton
                kind == CaptureKind.PRESS -> ControlCommand.CapturePress
                else -> ControlCommand.CaptureStick
            },
        )

    override fun endCapture(player: Int): Boolean =
        send(
            if (player > 1) ControlCommand.SlotCapture(player, SlotCaptureWant.OFF) else ControlCommand.CaptureOff,
        )

    private fun slotWant(kind: CaptureKind): SlotCaptureWant =
        when (kind) {
            CaptureKind.BUTTON -> SlotCaptureWant.BUTTON
            CaptureKind.STICK -> SlotCaptureWant.STICK
            CaptureKind.PRESS -> SlotCaptureWant.PRESS
        }

    override fun beginMonitor(player: Int): Boolean =
        send(if (player > 1) ControlCommand.SlotMonitor(player, true) else ControlCommand.MonitorOn)

    override fun endMonitor(player: Int): Boolean =
        send(if (player > 1) ControlCommand.SlotMonitor(player, false) else ControlCommand.MonitorOff)

    override fun addExtraPads(pads: List<ExtraPadSlot>): Boolean =
        toExtraSources(pads, readNodeUniqs()).all { send(ControlCommand.AddExtra(it)) }

    override fun clearCaptures() {
        files.captureFile.delete()
    }

    private fun launchArgs(
        request: MirrorStartRequest,
        extraSources: List<ExtraSource>,
        uniqs: Map<String, String>,
    ): List<String> {
        val playerOne =
            request.pausedPlayerOne ?: ExtraPadSlot(
                slot = 1,
                source = request.source,
                sourceGuid = request.sourceGuid,
                sourceStableId = request.sourceStableId,
                hideNodes = request.hideNodes,
            )
        return DaemonLaunch(
            source = playerOne.source,
            target = request.target,
            hiddenStateFile = files.hiddenStateFile.absolutePath,
            configFile = files.configFile.absolutePath,
            controlFifo = files.controlFifo.absolutePath,
            captureFile = files.captureFile.absolutePath,
            pidFile = files.pidFile.absolutePath,
            heartbeatFile = files.heartbeatFile.absolutePath,
            homeAsBack = request.homeAsBack,
            selectR1Home = request.selectR1Home,
            virtualMouse = request.virtualMouse,
            selectL1Back = request.selectL1Back,
            nintendoLayout = request.nintendoLayout,
            hideNodes = playerOne.hideNodes,
            extraSources = extraSources,
            sourceVendor = vendorProduct(playerOne.sourceGuid)?.first,
            sourceProduct = vendorProduct(playerOne.sourceGuid)?.second,
            sourceUniq = checkableUniq(playerOne.source, playerOne.sourceStableId, uniqs),
            primaryPaused = request.pausedPlayerOne != null,
        ).argv()
    }

    private fun toExtraSources(
        pads: List<ExtraPadSlot>,
        uniqs: Map<String, String>,
    ): List<ExtraSource> = pads.map { it.toExtraSource(checkableUniq(it.source, it.sourceStableId, uniqs)) }

    private fun readNodeUniqs(): Map<String, String> =
        runCatching(nodeUniqs)
            .onFailure { AppLog.w("RootMirrorProcess", "Could not read the input nodes' unique strings", it) }
            .getOrDefault(emptyMap())

    // The daemon compares this with what the node it opens reports. A firmware twin reports nothing,
    // while its stable id carries the real pad's address or serial, so sending that would have the
    // daemon refuse the pad. A node with its own string is still held to the expected one.
    private fun checkableUniq(
        path: String,
        stableId: String?,
        uniqs: Map<String, String>,
    ): String? = uniqOf(stableId)?.takeIf { !uniqs[path].isNullOrEmpty() }

    private fun send(command: ControlCommand): Boolean = sendCommand(files.ensureControlFifo(), command.line)

    // The log is append-only and the caller carries the offset, so two presses in quick succession
    // both survive — which a single-value file the daemon rewrote would not manage. A long one, which Test
    // leaves behind when it stays open, is moved away once it has been read, and the daemon begins another.
    override fun readCaptures(offset: Long): CaptureRead {
        val file = files.captureFile
        val read = readCaptures(file, offset)
        if (read.offset <= CAPTURE_MAX_BYTES || read.offset < file.length()) return read
        val finished = File(file.parentFile, "${file.name}.read")
        if (!file.renameTo(finished)) return read
        // What the daemon wrote since the read above.
        val rest = readCaptures(finished, read.offset)
        finished.delete()
        return CaptureRead(results = read.results + rest.results, offset = 0L)
    }

    private fun readCaptures(
        file: File,
        offset: Long,
    ): CaptureRead {
        val length = if (file.exists()) file.length() else 0L
        // A shorter file than we last read means it was cleared under us (a new wizard run); start
        // over rather than seeking past the end.
        val start = if (offset > length) 0L else offset
        if (length <= start) {
            return CaptureRead(offset = length)
        }

        val bytes =
            runCatching {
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

        val results =
            bytes
                .decodeToString(0, lastNewline)
                .lineSequence()
                .mapNotNull { parseCaptureLine(it) }
                .toList()
        // Advanced even when nothing parsed, so a line this build doesn't understand is stepped over
        // rather than re-read forever.
        return CaptureRead(results = results, offset = start + lastNewline + 1)
    }

    override fun appliedConfigGeneration(): Long? = freshHeartbeat()?.generation

    override fun daemonHandshake(): DaemonHandshake? =
        freshHeartbeat()?.let { heartbeat ->
            DaemonHandshake(compatible = heartbeat.speaksOurProtocol)
        }

    private fun freshHeartbeat(): Heartbeat? {
        val text = beatingText(files.heartbeatFile, uptimeNow) ?: return null
        // Half written reads as no report yet; the next read tries again.
        return runCatching { Heartbeat.decode(text) }.getOrNull()
    }

    private fun isHeartbeatFresh(): Boolean = isBeating(files.heartbeatFile, uptimeNow)

    // Null when the process exits between the check and the read.
    private fun readProcessState(pid: Int): String? =
        runCatching {
            val stat = File(procRoot, "$pid/stat").readText()
            val stateStart = stat.lastIndexOf(") ") + 2
            stat
                .substring(stateStart)
                .trim()
                .split(Regex("\\s+"))
                .firstOrNull()
        }.getOrNull()
}

internal const val CAPTURE_MAX_BYTES = 256 * 1024L

private val PRESS_VERBS = setOf("down", "up")

// One line of the daemon's capture log. Unknown verbs are ignored rather than treated as an error,
// so an older app talking to a newer daemon skips what it doesn't understand instead of failing.
internal fun parseCaptureLine(line: String): CaptureResult? {
    val parts = line.trim().split(' ').filter { it.isNotBlank() }
    return when (parts.firstOrNull()) {
        "button", "axis_button", "stick" -> parseStepLine(parts)
        in PRESS_VERBS -> parsePressLine(parts)
        "out", "in", "rest" -> parseMonitorLine(parts)
        else -> null
    }
}

/** What a button or stick capture step found. */
private fun parseStepLine(parts: List<String>): CaptureResult? =
    when {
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

        else -> null
    }

/** One control going down or coming back up in a press step. */
private fun parsePressLine(parts: List<String>): CaptureResult? =
    when {
        parts.size == 3 && parts[1] == "button" ->
            parts[2].toIntOrNull()?.let { CaptureResult.Press(axis = false, it, 0, down = parts[0] == "down") }

        parts.size == 4 && parts[1] == "axis" -> {
            val code = parts[2].toIntOrNull()
            val sign = parts[3].toIntOrNull()
            if (code != null &&
                sign != null
            ) {
                CaptureResult.Press(axis = true, code, sign, down = parts[0] == "down")
            } else {
                null
            }
        }

        else -> null
    }

/** An event or a resting axis, echoed while the monitor is on. */
private fun parseMonitorLine(parts: List<String>): CaptureResult? =
    when {
        parts.size == 4 && parts[0] == "out" -> {
            val values = parts.drop(1).map { it.toIntOrNull() }
            if (values.any { it == null }) null else CaptureResult.Forwarded(values[0]!!, values[1]!!, values[2]!!)
        }

        parts.size == 4 && parts[0] == "in" -> {
            val values = parts.drop(1).map { it.toIntOrNull() }
            if (values.any { it == null }) null else CaptureResult.Raw(values[0]!!, values[1]!!, values[2]!!)
        }

        parts.size == 3 && parts[0] == "rest" -> {
            val code = parts[1].toIntOrNull()
            val value = parts[2].toIntOrNull()
            if (code != null && value != null) CaptureResult.Rest(code, value) else null
        }

        else -> null
    }

private fun daemonConfig(
    generation: Long,
    homeAsBack: Boolean,
    selectR1Home: Boolean,
    virtualMouse: Boolean,
    selectL1Back: Boolean,
    mapping: ControllerMapping,
    extraMappings: Map<Int, ControllerMapping>,
) = DaemonConfig(
    generation,
    homeAsBack,
    selectR1Home,
    virtualMouse,
    mapping.configBindingRows(),
    extraMappings.mapValues { (_, table) -> table.configBindingRows() },
    selectL1Back,
)

private fun shellCommand(
    binary: File,
    argv: List<String>,
): List<String> = (listOf(binary.absolutePath) + argv).map { it.shellQuote() }

/** Android controller guid is product then vendor, 16 hex digits each. */
internal fun vendorProduct(guid: String?): Pair<Int, Int>? {
    if (guid == null || guid.length != 32 || guid.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
        return null
    }
    val product = guid.substring(0, 16).toIntOrNull(16) ?: return null
    val vendor = guid.substring(16, 32).toIntOrNull(16) ?: return null
    return vendor to product
}

internal fun uniqOf(stableId: String?): String? =
    stableId?.takeIf { it.startsWith("uniq/") }?.removePrefix("uniq/")?.takeIf { it.isNotBlank() }

private fun ExtraPadSlot.toExtraSource(uniq: String?): ExtraSource {
    val identity = vendorProduct(sourceGuid)
    return ExtraSource(
        path = source,
        slot = slot,
        hideNodes = hideNodes,
        vendor = identity?.first,
        product = identity?.second,
        uniq = uniq,
    )
}

/**
 * Ask the daemon to re-read its config.
 *
 * O_NONBLOCK is the load-bearing part: opening a fifo for writing normally blocks until a reader
 * shows up, so a daemon that has died would hang whoever toggled a switch, forever. Non-blocking
 * turns "nobody is listening" into an immediate failure, which is exactly the signal the caller
 * needs to fall back to a restart.
 */
private fun writeControlCommand(
    fifo: File,
    command: String,
): Boolean {
    val descriptor =
        runCatching {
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
