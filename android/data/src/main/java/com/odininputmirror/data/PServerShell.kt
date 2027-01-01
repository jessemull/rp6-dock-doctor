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
 *    discards the reply, and [read] stages the command's full output through an app-owned
 *    file that only this process can read.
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
    // On-device reads stage under /data/local/tmp. Tests inject [filesDir] so the JVM never needs
    // that path.
    private val readStagingDir: File = File("/data/local/tmp"),
    private val appUid: Int = android.os.Process.myUid(),
) : MirrorShell {
    constructor(context: Context, pserver: PServerTransactor = PServerExec.shared) : this(
        filesDir = context.applicationContext.filesDir,
        pserver = pserver,
    )

    // The debug and release apps can both be installed and share /data/local/tmp, so each one's
    // staging names carry its uid and the sweep never removes the other's in-flight reads.
    private val stagingPrefix = "$STAGING_PREFIX${appUid}_"

    override val isAvailable: Boolean get() = pserver.isAvailable

    override val isRegisteredButUnresponsive: Boolean get() = pserver.isRegisteredButUnresponsive

    override val status: PrivilegedServiceStatus get() = pserver.status

    override fun exec(command: String): Boolean = transact(command)

    override fun readFirstLine(command: String): String =
        locked { send(command) }
            .onFailure { AppLog.w(TAG, "PServer transact failed", it) }
            .getOrNull()
            .orEmpty()

    override fun read(command: String): String {
        // A UNIQUE staging file per call. read() runs concurrently with the supervisor's own poll
        // reads; a single shared file would let one call's output clobber another's in the window
        // between the (locked) transact and the (unlocked) readText, and would return stale content
        // from a prior call whenever a transact fails (the command never truncates the file). A
        // fresh name isolates each caller: on failure or empty output the file simply isn't there,
        // which reads back as "".
        val out = File(readStagingDir, "$stagingPrefix${readSeq.incrementAndGet()}$STAGING_SUFFIX")
        val outQ = out.absolutePath.shellQuote()
        // Write, read back and remove under ONE hold of [lock]. Released between the transact and
        // the readText, the staging sweep (or any other call) could run in the gap and delete the
        // file before it was read, which read back as "" with no other sign of failure.
        return locked {
            runCatching {
                try {
                    // Redirect the real output to a file (dodging the first-line-only reply) and
                    // make it app-readable. The command runs in a subshell so the redirect captures
                    // ALL of its output, not just its last simple command. No exit code is
                    // available; an empty file means the command produced nothing.
                    val delivered =
                        send("($command) > $outQ 2>/dev/null; chown $appUid $outQ; chmod 600 $outQ")
                            .onFailure { AppLog.w(TAG, "PServer transact failed", it) }
                            .isSuccess
                    if (!delivered) {
                        ""
                    } else {
                        runCatching { out.readText() }
                            .onFailure { AppLog.w(TAG, "Could not read PServer command output", it) }
                            .getOrDefault("")
                    }
                } finally {
                    // /data/local/tmp is not writable by the app, so unlink has to run as root.
                    send("rm -f $outQ")
                    out.delete()
                }
            }
        }.onFailure { AppLog.w(TAG, "PServer read failed", it) }
            .getOrDefault("")
            .orEmpty()
    }

    /**
     * Remove leftover staging files from a previous process. The app cannot list or unlink
     * `/data/local/tmp`, so the sweep runs as root. Call from a background thread.
     */
    override fun sweepReadStaging() {
        val dirQ = readStagingDir.absolutePath.shellQuote()
        transact("rm -f $dirQ/$stagingPrefix*$STAGING_SUFFIX")
        readStagingDir
            .listFiles { file ->
                file.name.startsWith(stagingPrefix) && file.name.endsWith(STAGING_SUFFIX)
            }?.forEach { leftover ->
                leftover.delete()
            }
        // Under the lock: send() writes a script and runs it while holding it.
        locked {
            runCatching {
                filesDir
                    .listFiles { file -> file.name.startsWith(COMMAND_SCRIPT_PREFIX) && file.name.endsWith(".sh") }
                    ?.forEach { leftover -> leftover.delete() }
                null
            }
        }.onFailure { AppLog.w(TAG, "Could not sweep leftover command scripts", it) }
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
        const val STAGING_PREFIX = "rp6dockdoctor_pserver_"
        const val STAGING_SUFFIX = ".out"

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

        // Monotonic suffix for per-call read staging files (unique within the process).
        val readSeq = AtomicLong(0)
    }
}
