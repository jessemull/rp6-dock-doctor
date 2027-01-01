package com.odininputmirror.data

import com.odininputmirror.protocol.DaemonKeeper
import java.io.File

/**
 * Runs `input_mirror --keeper` while dock extras are applied, so an uninstall (or Clear storage)
 * mid-dock still puts the user's values back. The keeper holds no devices; the app's own undock
 * restore is unchanged and does not depend on it.
 */
internal class ExtrasKeeper(
    private val files: InputMirrorFiles,
    private val shell: MirrorShell,
    private val uptimeNow: () -> Long = { android.os.SystemClock.uptimeMillis() },
    private val monoNow: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private var lastLaunchAtMs: Long? = null

    // An update leaves the old build's keeper running, and it may not read this build's plan.
    private var ofThisBuild = false

    /**
     * Start the keeper unless one of this build is already beating. Launches at most once per
     * [RELAUNCH_MS].
     */
    @Synchronized
    fun ensureRunning() {
        if (!ofThisBuild) ofThisBuild = files.isInstalledKeeperCurrent()
        if (ofThisBuild && isAlive()) return
        val last = lastLaunchAtMs
        val now = monoNow()
        if (last != null && now - last < RELAUNCH_MS) return
        lastLaunchAtMs = now
        if (!shell.isAvailable) return
        // Stopped before the new copy goes in, so a stop that is not delivered is tried again.
        val replacing = !ofThisBuild && isAlive()
        if (replacing && !clearKeeper(files.keeperBinary)) return
        val binary =
            runCatching { files.ensureKeeperInstalled() }
                .getOrElse {
                    AppLog.w(TAG, "Could not install the keeper", it)
                    return
                }
        // A keeper whose heartbeat went stale is wedged or gone; never run two.
        if (!replacing && !clearKeeper(binary)) return
        val argv =
            DaemonKeeper(
                restoreFile = files.restorePlanFile.absolutePath,
                pidFile = files.keeperPidFile.absolutePath,
                heartbeatFile = files.keeperHeartbeatFile.absolutePath,
            ).argv()
        val invocation = (listOf(binary.absolutePath) + argv).joinToString(" ") { it.shellQuote() }
        files.ensureDaemonLog()
        val launch = "{ $invocation >>${files.daemonLogFile.absolutePath.shellQuote()} 2>&1; }"
        if (!shell.launchDaemon(launch, binary)) {
            AppLog.w(TAG, "PServer could not deliver the keeper launch")
        } else {
            AppLog.i(TAG, "Keeper started")
        }
    }

    /** Stop the keeper. A signal never replays, so this is safe whatever the plan says. */
    @Synchronized
    fun stop() {
        lastLaunchAtMs = null
        if (!files.keeperPidFile.exists() && !files.keeperHeartbeatFile.exists()) return
        if (!shell.isAvailable) return
        if (clearKeeper(files.keeperBinary)) AppLog.i(TAG, "Keeper stopped")
    }

    // Kill, then remove the pid and heartbeat. False, with the files left for a later attempt, when
    // PServer did not deliver either command.
    private fun clearKeeper(binary: File): Boolean {
        val delivered =
            shell.exec(stopMirrorCommand(binary)) &&
                shell.exec(
                    "rm -f ${files.keeperPidFile.absolutePath.shellQuote()} " +
                        files.keeperHeartbeatFile.absolutePath.shellQuote(),
                )
        if (!delivered) AppLog.w(TAG, "PServer could not deliver the keeper stop")
        return delivered
    }

    private fun isAlive(): Boolean = isBeating(files.keeperHeartbeatFile, uptimeNow)

    private companion object {
        const val TAG = "ExtrasKeeper"
        const val RELAUNCH_MS = 30_000L
    }
}
