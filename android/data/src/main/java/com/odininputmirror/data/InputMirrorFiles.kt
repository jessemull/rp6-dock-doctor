package com.odininputmirror.data

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

internal fun makeOwnFifo(path: String) = Os.mkfifo(path, OsConstants.S_IRUSR or OsConstants.S_IWUSR)

internal class InputMirrorFiles(
    private val filesDir: File,
    // Injected for the same reason openBinaryAsset is: android.system.Os is a stub on the JVM, and
    // the file layout deserves to stay unit-testable without a device or Robolectric. Declared
    // ahead of openBinaryAsset so that stays the last parameter, and callers keep passing it as a
    // trailing lambda.
    private val makeFifo: (String) -> Unit = ::makeOwnFifo,
    private val isFifo: (String) -> Boolean = { path ->
        OsConstants.S_ISFIFO(Os.stat(path).st_mode)
    },
    private val openBinaryAsset: () -> InputStream,
) {
    constructor(context: Context, makeFifo: (String) -> Unit = ::makeOwnFifo) : this(
        filesDir = context.filesDir,
        makeFifo = makeFifo,
        openBinaryAsset = { context.assets.open(BINARY_ASSET_PATH) },
    )

    val pidFile: File
        get() = File(filesDir, "input_mirror.pid")

    val heartbeatFile: File
        get() = File(filesDir, "input_mirror.heartbeat")

    // Record of the /dev/input nodes the running daemon has hidden (path + device number). Survives
    // a crash so the daemon's --heal mode can restore an orphaned node the crash left behind.
    val hiddenStateFile: File
        get() = File(filesDir, "input_mirror.hidden")

    // The live options the daemon re-reads on demand, and the fifo it is told to re-read them on.
    val configFile: File
        get() = File(filesDir, "input_mirror.config.json")

    // Append-only log of what the daemon saw during a capture step.
    val captureFile: File
        get() = File(filesDir, "input_mirror.capture")

    val controlFifo: File
        get() = File(filesDir, "input_mirror.ctl")

    private val fifoLock = Any()

    /**
     * Create the control fifo if it isn't already there.
     *
     * It lives in the app's own directory and is created by the app, which is the whole point: the
     * app owns the path so no privileged call is needed to make it, and the daemon — running as
     * root — can read it. That keeps every settings change off the PServer transaction queue, which
     * is serialized process-wide and would otherwise be in the path of a toggle.
     */
    fun ensureControlFifo(): File =
        synchronized(fifoLock) {
            val fifo = controlFifo
            if (!fifo.exists()) {
                makeFifo(fifo.absolutePath)
                return fifo
            }
            // A stat failure is not "this is not a fifo". Deleting on that guess unlinks a fifo the
            // daemon already has open, and it never sees commands written to the replacement.
            val existingIsFifo =
                try {
                    isFifo(fifo.absolutePath)
                } catch (error: Exception) {
                    AppLog.w("InputMirrorFiles", "Could not stat the control fifo; leaving it in place", error)
                    return fifo
                }
            if (existingIsFifo) {
                return fifo
            }
            // A leftover of the wrong kind (a plain file from an interrupted write, say) would make
            // mkfifo fail with EEXIST forever, so replace anything that is not already a fifo.
            fifo.delete()
            makeFifo(fifo.absolutePath)
            fifo
        }

    /**
     * Replace the config the daemon reads, atomically.
     *
     * Written to a sibling temp file and renamed into place: rename within one filesystem is atomic,
     * so the daemon can never read a half-written document, and neither side needs a lock.
     */
    fun writeConfig(json: String) {
        val temp = File(filesDir, "${configFile.name}.tmp")
        temp.writeText(json)
        if (!temp.renameTo(configFile)) {
            temp.delete()
            throw IOException("Could not replace ${configFile.name}")
        }
    }

    // The bundled asset cannot change while the app runs (an update restarts the process), so it is
    // hashed once. The installed copy is re-hashed only when its size or mtime moved.
    private val assetSha: ByteArray by lazy { openBinaryAsset().use { it.sha256() } }
    private var installedShaCache: Triple<Long, Long, ByteArray>? = null

    /** Where the daemon is installed and run from, whether or not it is there yet. */
    val installedBinary: File
        get() = File(File(filesDir, "bin"), "input_mirror")

    /**
     * Whether the installed daemon is the one this build bundles.
     *
     * A mirror start and a heal both rewrite the installed copy when it is missing or stale. After a start, the installed copy is the binary the running daemon was
     * launched from. After an app update the process restarts but the daemon, a root process of its
     * own, keeps running: this is what tells the supervisor that the mirror on screen is still the
     * previous version's, and has to be restarted to pick up the fix that update shipped.
     */
    fun isInstalledBinaryCurrent(): Boolean {
        val target = installedBinary
        if (!target.isFile) {
            return false
        }
        val size = target.length()
        val modified = target.lastModified()
        val cached = installedShaCache
        val installed =
            if (cached != null && cached.first == size && cached.second == modified) {
                cached.third
            } else {
                val sha =
                    runCatching { target.inputStream().use { it.sha256() } }
                        .onFailure { AppLog.w("InputMirrorFiles", "Could not hash the installed daemon", it) }
                        .getOrNull() ?: return false
                installedShaCache = Triple(size, modified, sha)
                sha
            }
        return installed.contentEquals(assetSha)
    }

    // What `input_mirror --keeper` watches, and the keeper's own files. A separate copy of the binary
    // under another name, so the mirror's pidof/exe checks never see the keeper and a mirror
    // stop never takes it down with the mirror.
    val restorePlanFile: File
        get() = File(filesDir, "input_mirror.restore")

    val keeperBinary: File
        get() = File(File(filesDir, "bin"), KEEPER_NAME)

    val keeperPidFile: File
        get() = File(filesDir, "$KEEPER_NAME.pid")

    val keeperHeartbeatFile: File
        get() = File(filesDir, "$KEEPER_NAME.heartbeat")

    /** Whether the installed keeper, which a running one was started from, is the one this build bundles. */
    fun isInstalledKeeperCurrent(): Boolean =
        runCatching { keeperBinary.inputStream().use { it.sha256() }.contentEquals(assetSha) }.getOrDefault(false)

    fun ensureBinaryInstalled(): File = installBundledBinary("input_mirror")

    fun ensureKeeperInstalled(): File = installBundledBinary(KEEPER_NAME)

    private fun installBundledBinary(name: String): File {
        val binDir = File(filesDir, "bin")
        if (!binDir.exists()) {
            binDir.mkdirs()
        }

        val target = File(binDir, name)

        // Reuse the installed copy only when its content hashes equal to the bundled asset. The
        // binary is executed AS ROOT, so a stale or tampered copy must never run: content hashing
        // (rather than an mtime-vs-package-update shortcut) re-extracts on any mismatch. Mirror
        // starts are rare (dock events), so hashing both sides is cheap.
        val assetSha = openBinaryAsset().use { it.sha256() }
        val installedSha =
            if (target.exists()) {
                runCatching { target.inputStream().use { it.sha256() } }
                    .onFailure { AppLog.w("InputMirrorFiles", "Could not hash the installed $name", it) }
                    .getOrNull()
            } else {
                null
            }
        if (assetSha.contentEquals(installedSha)) {
            return target
        }

        val temp = File(binDir, "$name.tmp")
        openBinaryAsset().use { input ->
            temp.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        if (target.exists()) {
            target.delete()
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }

        target.setReadable(true, false)
        target.setExecutable(true, false)
        // Drop any hash cached against the previous installed bytes (app update / re-extract).
        if (name == "input_mirror") installedShaCache = null
        return target
    }

    fun clearProcessFiles() {
        pidFile.delete()
        heartbeatFile.delete()
    }

    // Everything the daemon prints. It only ever writes to stderr on something worth knowing — a
    // node it could not open or grab, a source that went away. The app keeps that stream here so a
    // failed mirror on someone else's hardware has an explanation.
    val daemonLogFile: File
        get() = File(filesDir, "input_mirror.log")

    val previousDaemonLogFile: File
        get() = File(filesDir, "input_mirror.log.1")

    /**
     * Make the daemon log ready for a launch and mark where this launch begins.
     *
     * Created HERE, by the app, so the app owns it: the daemon runs as root and only appends, and an
     * appended file keeps its owner and mode, so the app can always read and rotate it. One previous
     * file is kept, so the launch that failed is still there after the retry that followed it.
     */
    fun prepareDaemonLog(header: String) {
        runCatching {
            val log = daemonLogFile
            if (log.length() > MAX_DAEMON_LOG_BYTES) {
                previousDaemonLogFile.delete()
                log.renameTo(previousDaemonLogFile)
            }
            log.appendText("$header\n")
        }.onFailure { AppLog.w("InputMirrorFiles", "Could not prepare the daemon log", it) }
    }

    /** Create the daemon log, as the app, before a root command that only appends to it. */
    fun ensureDaemonLog() {
        runCatching { daemonLogFile.createNewFile() }
            .onFailure { AppLog.w("InputMirrorFiles", "Could not create the daemon log", it) }
    }

    private companion object {
        const val BINARY_ASSET_PATH = "input_mirror/input_mirror"
        const val MAX_DAEMON_LOG_BYTES = 64 * 1024L
        const val KEEPER_NAME = "rp6dd_keeper"
    }
}

private fun InputStream.sha256(): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest()
}
