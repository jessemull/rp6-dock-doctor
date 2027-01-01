package com.odininputmirror.data

import android.content.Context
import android.os.Trace
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

/**
 * [MirrorShell] backed by the stock firmware's PServerBinder service — root without su.
 *
 * Four properties of the service shape this implementation (validated on-device):
 *  - A command longer than about 250 bytes returns an empty success WITHOUT running. Every call
 *    goes through [send], which stages long commands in a script (see [MAX_COMMAND_BYTES]).
 *  - A transact blocks for as long as its command runs (a 130 s command held the caller for
 *    130 s), so every command runs under `timeout` and a hung one is killed at
 *    [COMMAND_TIMEOUT_S] instead of freezing the supervisor.
 *  - It returns only the FIRST line of a command's stdout and no exit code. [exec] therefore
 *    discards the reply, and [read] has the command's full output written to a file this app
 *    made for it, private to this app.
 *  - Transacts from separate processes run concurrently. Calls in this process are still
 *    serialized behind [lock], because [launchDaemon] and the stop path depend on that ordering;
 *    the wait for the lock is bounded so a stuck call fails other callers instead of queueing them.
 *
 * Daemon launches go through [launchDaemon], never through [exec] with a trailing `&`: a directly
 * backgrounded child is SIGHUP'd when the transact returns, and so is a `setsid` session leader.
 * input_mirror exits cleanly on SIGHUP, so both look like a daemon that never started.
 */
internal class PServerShell(
    private val filesDir: File,
    private val pserver: PServerTransactor,
    // Where earlier versions left the output of a read cut short; only swept now.
    private val oldStagingDir: File = File("/data/local/tmp"),
    private val appUid: Int = android.os.Process.myUid(),
) : MirrorShell {
    constructor(context: Context, pserver: PServerTransactor = PServerExec.shared) : this(
        filesDir = context.applicationContext.filesDir,
        pserver = pserver,
    )

    // The debug and release apps can both be installed and share [oldStagingDir], so the names carry
    // the app's uid and the sweep never removes the other's.
    private val oldStagingPrefix = "$OLD_STAGING_PREFIX${appUid}_"

    override val isAvailable: Boolean get() = pserver.isAvailable

    override val isRegisteredButUnresponsive: Boolean get() = pserver.isRegisteredButUnresponsive

    override val status: PrivilegedServiceStatus get() = pserver.status

    override fun exec(command: String): Boolean = transact(command)

    override fun readFirstLine(command: String): String =
        locked { send(command) }
            .onFailure { AppLog.w(TAG, "PServer transact failed", it) }
            .getOrNull()
            .orEmpty()

    override fun read(command: String): String =
        // Run, read back and remove under ONE hold of [lock]: the sweep takes it too, and would
        // otherwise delete the file before it was read, which reads back as "" with no other sign.
        locked { runCatching { readThroughFile(command) } }
            .onFailure { AppLog.w(TAG, "PServer read failed", it) }
            .getOrNull()
            .orEmpty()

    // The file is this app's before root writes to it, so it needs no root command to hand it over or
    // to remove it. A name of its own per call: what a failed command leaves behind is an empty file,
    // never an earlier call's output.
    private fun readThroughFile(command: String): String {
        val out = File(filesDir, "$READ_PREFIX${readSeq.incrementAndGet()}$READ_SUFFIX")
        return try {
            out.delete()
            out.createNewFile()
            // A subshell, so ALL of the output is captured, not just the last simple command's.
            send("($command) > ${out.absolutePath.shellQuote()} 2>/dev/null").getOrThrow()
            out.readText()
        } finally {
            out.delete()
        }
    }

    /** Remove what reads and commands cut short by a process death left. Call from a background thread. */
    override fun sweepReadStaging() {
        // The app cannot list or unlink there, so this part runs as root.
        transact("rm -f ${oldStagingDir.absolutePath.shellQuote()}/$oldStagingPrefix*$READ_SUFFIX")
        // Under the lock: reads and long commands use their files while holding it.
        locked {
            runCatching {
                filesDir
                    .listFiles { file ->
                        (file.name.startsWith(READ_PREFIX) && file.name.endsWith(READ_SUFFIX)) ||
                            (file.name.startsWith(COMMAND_SCRIPT_PREFIX) && file.name.endsWith(".sh"))
                    }?.forEach { leftover -> leftover.delete() }
                null
            }
        }.onFailure { AppLog.w(TAG, "Could not sweep leftover command files", it) }
    }

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean {
        // Run the daemon in the FOREGROUND inside a script, then background the whole `sh`. A direct
        // `bin &` gets SIGHUP'd when the transact returns (input_mirror catches SIGHUP → exits); an
        // intermediate live `sh` keeps it alive. Do NOT use setsid — a session leader also gets
        // SIGHUP'd. Validated on-device.
        // Write to a temp file and atomically rename over the real script. A plain writeText would
        // truncate/rewrite the SAME inode a still-starting `sh` from a previous launch may be
        // mid-reading (sh reads its script incrementally) — the rename gives the new launch a fresh
        // inode while any old reader keeps its own.
        val launcher = File(filesDir, DAEMON_SCRIPT)
        val staging = File(filesDir, "$DAEMON_SCRIPT.tmp")
        staging.writeText("$command >/dev/null 2>&1\n")
        staging.setReadable(true, false)
        staging.setExecutable(true, false)
        if (!staging.renameTo(launcher)) {
            // Same-directory rename should never fail; if it somehow does, fall back to the direct
            // write rather than not launching at all.
            launcher.writeText("$command >/dev/null 2>&1\n")
            launcher.setReadable(true, false)
            launcher.setExecutable(true, false)
            staging.delete()
        }
        // The transact returns when this shell exits, which can be before that script has exec'd
        // input_mirror. PServer calls are serialized
        // on [lock], so a stop cannot start until this transact returns, and stop's pidof would
        // then see no daemon, clear the heartbeat, and leave the process that appears a moment
        // later hiding the pad after the user turned the mirror off. Stay inside this transact
        // until this app's own daemon is running (or the short wait expires); another app's
        // input_mirror must not end the wait early. Delivery is still all PServer reports; the wait
        // is what closes the race, not an exit code.
        val script = launcher.absolutePath.shellQuote()
        val own = ownDaemonPids(binary)
        val launch =
            buildString {
                append("sh $script </dev/null >/dev/null 2>&1 & ")
                append("i=0; $own; while [ -z \"\$pids\" ] && [ \$i -lt 20 ]; do ")
                append("sleep 0.1; i=\$((i+1)); $own; done; ")
                append("[ -n \"\$pids\" ]")
            }
        return transact(launch)
    }

    // True when the transact reached the service (delivery only — PServer exposes no exit code).
    private fun transact(command: String): Boolean =
        locked { send(command) }
            .onFailure { AppLog.w(TAG, "PServer transact failed", it) }
            .isSuccess

    // Call with [lock] held. A command too long for the service is staged in an app-owned script
    // (root can read filesDir) and run as `sh <script>`, which always fits.
    private fun send(command: String): Result<String?> {
        // Named so a trace of an optimized build shows how many commands ran and for how long.
        Trace.beginSection(TRACE_COMMAND)
        return try {
            transactBounded(command)
        } finally {
            Trace.endSection()
        }
    }

    private fun transactBounded(command: String): Result<String?> {
        val wrapped = bounded(command)
        if (wrapped.toByteArray().size <= MAX_COMMAND_BYTES) return pserver.executeAsRoot(wrapped)
        val script = File(filesDir, "$COMMAND_SCRIPT_PREFIX${readSeq.incrementAndGet()}.sh")
        return try {
            script.writeText("$command\n")
            script.setReadable(true, false)
            pserver.executeAsRoot(boundedScript(script))
        } catch (e: java.io.IOException) {
            Result.failure(e)
        } finally {
            script.delete()
        }
    }

    private fun locked(block: () -> Result<String?>): Result<String?> {
        if (!lock.tryLock(LOCK_WAIT_S, TimeUnit.SECONDS)) {
            return Result.failure(IllegalStateException("PServer busy for ${LOCK_WAIT_S}s; call dropped"))
        }
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    internal companion object {
        const val TAG = "PServerShell"
        const val TRACE_COMMAND = "pserver"
        const val DAEMON_SCRIPT = "pserver_daemon.sh"
        const val OLD_STAGING_PREFIX = "rp6dockdoctor_pserver_"
        const val READ_PREFIX = "pserver_read_"
        const val READ_SUFFIX = ".out"

        /** Longest any one privileged command may run; the slowest real one (BT bounce) takes ~4 s. */
        const val COMMAND_TIMEOUT_S = 20

        /** Longest a caller waits behind another in-process call: one full command plus slack. */
        const val LOCK_WAIT_S = COMMAND_TIMEOUT_S + 10L

        /**
         * [command] under `timeout`, SIGKILLed at [COMMAND_TIMEOUT_S]. A child the command
         * backgrounds (the daemon launcher) is not signalled when the command finishes normally.
         */
        fun bounded(command: String): String =
            "/system/bin/timeout -s KILL $COMMAND_TIMEOUT_S sh -c ${command.shellQuote()}"

        fun boundedScript(script: File): String =
            "/system/bin/timeout -s KILL $COMMAND_TIMEOUT_S sh ${script.absolutePath.shellQuote()}"

        /**
         * Longest command PServerBinder runs. Longer ones return an empty success without running
         * (on-device: 247 bytes ran, 259 did not), so [send] stages them in a script instead.
         */
        const val MAX_COMMAND_BYTES = 240
        const val COMMAND_SCRIPT_PREFIX = "pserver_cmd_"

        // Serializes this process's calls; see the class comment.
        val lock = ReentrantLock()

        // Monotonic suffix for per-call files (unique within the process).
        val readSeq = AtomicLong(0)
    }
}
