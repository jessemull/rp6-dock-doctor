package com.odininputmirror.data

import android.annotation.SuppressLint
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import java.lang.reflect.InvocationTargetException
import java.nio.charset.Charset

/**
 * Runs a privileged command as root and returns its (first-line) stdout, or a failure. The seam
 * that lets [PServerShell] be unit-tested without a live binder; the production impl is [PServerExec].
 */
internal interface PServerTransactor {
    /** True when the backend can actually run privileged commands on this device. */
    val isAvailable: Boolean

    /**
     * True when the service is published but will not answer — distinct from absent, and worth
     * telling apart: "your device doesn't ship this" is plainly wrong on hardware that does.
     */
    val isRegisteredButUnresponsive: Boolean get() = false

    /** [isAvailable], and when it is false, why. */
    val status: PrivilegedServiceStatus
        get() =
            when {
                isAvailable -> PrivilegedServiceStatus.Available
                isRegisteredButUnresponsive -> PrivilegedServiceStatus.Unresponsive
                else -> PrivilegedServiceStatus.Absent
            }

    /** Runs [command] as root; returns its stdout reply, or a failure if the transact didn't land. */
    fun executeAsRoot(command: String): Result<String?>
}

/**
 * No-root privileged command execution via the stock firmware's `PServerBinder` service.
 *
 * This is the same "ClusterTune" technique PULSE uses: the handheld's own firmware ships a
 * privileged system service that runs a shell command as root. We grab its binder by name via
 * reflection and drive it directly with a raw transact — no Magisk, no user-granted su.
 *
 * Mechanism mirrored from keiretrogaming/pulse (RootExec.kt):
 *   ServiceManager.getService("PServerBinder") -> IBinder
 *   binder.transact(0, data{ writeStringArray([cmd, "1"]) }, reply, 0)
 *   reply.createByteArray() -> stdout as UTF text
 *
 * PULSE only ever runs short, fire-and-forget commands (sysfs writes + `cat` reads). This app also
 * relies on the service being able to open /dev/input and /dev/uinput and to keep a backgrounded
 * daemon alive after the transact returns; both were confirmed on-device before the mirror was wired
 * to it.
 */
@SuppressLint("DiscouragedPrivateApi", "PrivateApi")
internal class PServerExec(
    // Both are injected so the verdict and its backoff can be tested without the firmware service.
    private val lookup: () -> IBinder? = ::lookUpPServer,
    private val nanoTime: () -> Long = System::nanoTime,
) : PServerTransactor {
    // The binder is cached but NOT immortal: if the firmware service restarts, the old IBinder goes
    // dead and every transact would fail forever. [binder] re-resolves a dead/missing handle so the
    // mirror recovers instead of silently failing until the app process is killed.
    @Volatile
    private var cachedBinder: IBinder? = null

    // Whether the service actually answered a transaction, cached per resolved binder. Null until
    // probed.
    @Volatile
    private var respondsToTransactions: Boolean? = null

    // When the service was last found unresponsive, and how long to trust that before re-probing.
    @Volatile
    private var unresponsiveSinceNs = 0L

    @Volatile
    private var reprobeBackoffMs = REPROBE_INITIAL_MS / 2

    // Set once the lookup or a transaction was refused with a SecurityException: the firmware has
    // the service but will not let this app use it, which needs different advice from a ROM
    // without it.
    @Volatile
    private var accessDenied = false

    private val probeLock = Any()
    private val transactLock = Any()

    /*
     * Registered is not the same as working. The AYN Odin 2 Mini publishes PServerBinder — the
     * handle resolves and `isBinderAlive` is true — but every transaction against it throws
     * DeadObjectException, because the process behind the service is gone. Judging availability by
     * the handle alone left that device with an app that looked installed and simply did nothing:
     * no controllers, no error, nothing to act on. So availability means "answered a real
     * transaction", and a device that cannot be driven is told so.
     */
    override val isAvailable: Boolean
        get() {
            if (binder() == null) {
                return false
            }
            cachedVerdict()?.let { return it }
            // One probe at a time. On a cold start the supervisor and the screen both ask at once,
            // and one probe answers both: the second caller waits here and takes the first one's
            // answer instead of paying for a transaction of its own.
            synchronized(probeLock) {
                cachedVerdict()?.let { return it }
                // Cheapest command there is; only whether the transaction lands matters.
                val ok =
                    executeAsRoot("true")
                        .onFailure { AppLog.w("PServerExec", "$SERVICE_NAME did not answer the probe", it) }
                        .isSuccess
                respondsToTransactions = ok
                if (ok) {
                    reprobeBackoffMs = REPROBE_INITIAL_MS / 2
                } else {
                    unresponsiveSinceNs = nanoTime()
                    reprobeBackoffMs = (reprobeBackoffMs * 2).coerceAtMost(REPROBE_MAX_MS)
                }
                return ok
            }
        }

    /**
     * The cached verdict, or null when a probe is due. "Unresponsive" is not permanent: a service
     * that was restarting, or locked down and later reopened, is re-probed on a backoff. A dead
     * binder fails at once, so a re-probe on hardware that never answers costs almost nothing.
     */
    private fun cachedVerdict(): Boolean? {
        val verdict = respondsToTransactions ?: return null
        if (verdict) return true
        val since = unresponsiveSinceNs
        val elapsedMs = (nanoTime() - since) / 1_000_000
        return if (since != 0L && elapsedMs < reprobeBackoffMs) false else null
    }

    /** True when the service exists but refuses to answer — the Odin 2 Mini case. */
    override val isRegisteredButUnresponsive: Boolean
        get() = binder() != null && !isAvailable

    /*
     * A lookup SELinux refuses does not throw: servicemanager logs the denial and returns null, the
     * same answer as for a ROM without the service. The service list tells those apart when the app
     * may read it; when it may not, a refused lookup still reads as absent.
     */
    override val status: PrivilegedServiceStatus
        get() =
            when {
                binder() == null ->
                    if (accessDenied ||
                        isListed
                    ) {
                        PrivilegedServiceStatus.AccessDenied
                    } else {
                        PrivilegedServiceStatus.Absent
                    }
                isAvailable -> PrivilegedServiceStatus.Available
                accessDenied -> PrivilegedServiceStatus.AccessDenied
                else -> PrivilegedServiceStatus.Unresponsive
            }

    private val isListed: Boolean by lazy {
        runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val names = serviceManager.getDeclaredMethod("listServices").invoke(null) as? Array<*>
            names?.contains(SERVICE_NAME) == true
        }.onFailure { AppLog.w("PServerExec", "Could not list PServer services", it) }
            .getOrDefault(false)
    }

    private fun binder(): IBinder? {
        val current = cachedBinder
        if (current != null && current.isBinderAlive) {
            return current
        }
        // Keep a prior DeadObject "unresponsive" verdict so its re-probe backoff still applies.
        // Only clear unknown/positive caches on refresh.
        if (respondsToTransactions != false) {
            respondsToTransactions = null
        }
        return resolveBinder().also { cachedBinder = it }
    }

    private fun resolveBinder(): IBinder? =
        runCatching(lookup)
            .onFailure {
                if ((it as? InvocationTargetException)?.targetException is SecurityException) accessDenied = true
                AppLog.w("PServerExec", "Could not resolve $SERVICE_NAME", it)
            }.getOrNull()

    // Serialized here, not only in [PServerShell]: the availability probe above calls this directly,
    // outside the shell's lock. Overlapping transactions are served, but every command this
    // process sends assumes the previous one has finished.

    /** Runs [command] through PServer as root and returns its stdout, or a failure. */
    override fun executeAsRoot(command: String): Result<String?> =
        synchronized(transactLock) {
            executeLocked(command)
        }

    private fun executeLocked(command: String): Result<String?> {
        val target = binder() ?: return Result.failure(IllegalStateException("$SERVICE_NAME not available"))

        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            // Second element "1" is PULSE's run-as-root flag; kept identical to match the service's
            // expected argument shape.
            data.writeStringArray(arrayOf(command, "1"))
            val handled = target.transact(TRANSACTION_EXEC, data, reply, 0)
            if (handled) {
                respondsToTransactions = true
                Result.success(decodeReply(reply))
            } else {
                Result.failure(IllegalStateException("$SERVICE_NAME did not handle the exec transaction"))
            }
        } catch (throwable: Throwable) {
            if (throwable is SecurityException) accessDenied = true
            if (throwable is DeadObjectException) {
                // Drop the dead handle; isAvailable re-probes on its backoff.
                cachedBinder = null
                respondsToTransactions = false
                unresponsiveSinceNs = nanoTime()
            }
            Result.failure(throwable)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun decodeReply(reply: Parcel): String? =
        reply
            .createByteArray()
            ?.toString(Charset.defaultCharset())
            ?.trim()
            ?.let { if (it == "null") null else it }

    companion object {
        /**
         * One per process.
         *
         * [isAvailable] caches its verdict, but the cache lives on the instance — so a fresh
         * PServerExec per caller threw that away and paid the blocking probe transact again. With
         * the supervisor, the screen and the two startup entry points each building their own, the
         * device was probed several times over at process start, on the main thread, and on hardware
         * where the service is registered but dead (the Odin 2 Mini) every one of those was a
         * synchronous call into a system service that never answers.
         */
        val shared: PServerExec by lazy { PServerExec() }

        private const val REPROBE_INITIAL_MS = 60_000L
        private const val REPROBE_MAX_MS = 15 * 60_000L
        private const val SERVICE_NAME = "PServerBinder"
        private const val TRANSACTION_EXEC = 0

        private fun lookUpPServer(): IBinder? {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val getService = serviceManager.getDeclaredMethod("getService", String::class.java)
            return getService.invoke(null, SERVICE_NAME) as? IBinder
        }
    }
}
