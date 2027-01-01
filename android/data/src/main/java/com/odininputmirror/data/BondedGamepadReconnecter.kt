package com.odininputmirror.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.odininputmirror.domain.usecase.UndoSystemChanges

/**
 * Host-initiated reconnect for pads this app already knows.
 *
 * Allowlist only: MAC addresses learned from Controllers slot stableIds (`uniq/<mac>`), or the
 * leftover manual pick while every slot is empty. Never grows from every live pad and never
 * probes the rest of the bonded set.
 *
 * A normal app cannot call HID `connect()` (`BLUETOOTH_PRIVILEGED`). Running that call through
 * PServer as root also fails on stock Retroid firmware: the `pservice` SELinux domain cannot see
 * the `bluetooth_manager` binder (`BluetoothAdapter` is null under root `app_process`). What *does*
 * work as root is `cmd bluetooth_manager disable/enable`, which restarts the host stack so bonded
 * pads that are already on (or that wake afterward) can attach again. Only used once per drop, when
 * every allowlisted pad is fully HID-disconnected and no other controller or audio device is connected
 * over Bluetooth.
 */
class BondedGamepadReconnecter(
    context: Context,
    private val shell: MirrorShell,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var lastAttemptElapsedMs = 0L
    private var bouncesThisBoot = 0
    private val currentBoot by lazy { readBootCount() }

    // Allowlisted MACs seen connected since the dock session began, less those a bounce was already
    // spent on: one that never comes back was switched off. Worker thread only.
    private val seenThisSession = mutableSetOf<String>()

    // When each seen MAC was first read as disconnected, for as long as it stays so. Worker thread only.
    private val droppedSinceMs = mutableMapOf<String, Long>()

    // When Bluetooth audio was last found connected with a pad down. Worker thread only.
    private var audioSeenMs: Long? = null

    // When the pads were last read. Worker thread only.
    private var lastReadMs = 0L

    /**
     * The last bounce did not finish. Kept after undocking, when the user can read it, until a bounce
     * or the pad itself succeeds, the next dock session begins, or restarting is turned off with
     * Bluetooth on.
     */
    @Volatile
    var restartFailed = false
        private set
    private var sessionEnded = false

    // The adapter was off when last checked with an enable pending. Worker thread only.
    @Volatile private var foundOff = false

    // Also written by Turn Off on another thread; only throttles a retry.
    @Volatile
    private var lastPendingEnableMs = 0L
    private var loggedConnectPermission = false
    private var loggedPserverUnavailable = false
    private var loggedAudioHold = false
    private var loggedBackUnreadable = false

    @Volatile
    private var hidHost: BluetoothProfile? = null

    @Volatile
    private var hidProxyRequested = false

    private val hidLock = Any()
    private var hidSession = 0

    /**
     * Replace the allowlist with MACs from the current Controllers slots.
     *
     * Safe to call every tick. An empty collection clears the list: a pad the user no longer has
     * configured must not keep triggering a Bluetooth bounce.
     */
    fun remember(configuredStableIds: Collection<String>) {
        val macs = configuredStableIds.mapNotNull { macFromStableId(it) }.toSet()
        if (macs == loadAllowlist()) {
            return
        }
        // Copy: Android SharedPreferences reuses the getStringSet instance and can drop writes.
        prefs.edit().putStringSet(KEY_ALLOWLIST, HashSet(macs)).apply()
        AppLog.i(TAG, "Allowlist now has ${macs.size} pad MAC(s)")
    }

    /**
     * Empty the allowlist. The bounce counters stay: they cap bounces per boot, and a reset must not
     * hand out a fresh allowance.
     */
    fun forgetPads() {
        prefs.edit().remove(KEY_ALLOWLIST).commit()
    }

    /**
     * If a pad seen connected this dock session has dropped, bounce the Bluetooth adapter so the
     * host retries its bond. Every drop must have lasted [BluetoothBouncePolicy.DROP_CONFIRM_MS],
     * and each gets one bounce. No-op when the allowlist is empty, when any controller is connected
     * or connecting over Bluetooth, or when HID state cannot be read. While headphones or speakers
     * are connected the drop waits, and can still be acted on once they have been gone as long: they too
     * may come back by themselves.
     *
     * [inUseStableIds] are the pads being forwarded. One the app picked by itself is not on the
     * allowlist, so it never causes a bounce, but a bounce would cut it off mid-game.
     */
    fun reconnectIfNeeded(inUseStableIds: Collection<String> = emptyList()): Int {
        // Taken first: a close() that lands during this call keeps it from binding a new proxy.
        val session = synchronized(hidLock) { hidSession }
        val now = SystemClock.elapsedRealtime()
        restoreBounceCounters(now)
        if (sessionEnded) {
            sessionEnded = false
            restartFailed = false
        }

        if (!hasConnectPermission()) {
            if (!loggedConnectPermission) {
                loggedConnectPermission = true
                AppLog.w(TAG, "BLUETOOTH_CONNECT not granted; cannot auto-connect pads")
            }
            return 0
        }

        val allowlist = loadAllowlist()
        if (allowlist.isEmpty()) {
            return 0
        }

        val adapter = adapterOrNull() ?: return 0
        if (!adapter.isEnabled) {
            // The user turned it off; when it is back on, its pads get the full wait to reconnect.
            droppedSinceMs.clear()
            return 0
        }
        ensureHidProxy(adapter, session)
        // Not watched for a while, so a pad may have come back and gone again: its wait starts over.
        if (now - lastReadMs > MAX_READ_GAP_MS) droppedSinceMs.clear()
        lastReadMs = now

        val host = hidHost
        if (host == null) {
            // Without HID state we cannot tell connecting from disconnected.
            return 0
        }

        // Asked for once: each question about one pad is a call into the Bluetooth process, and a pad in
        // play is on this list.
        val connected =
            runCatching { host.connectedDevices.orEmpty().map { normalizeMac(it.address) } }
                .onFailure { AppLog.w(TAG, "Could not list connected controllers", it) }
                .getOrNull()
        // Read every tick, ahead of the rate limit, so a pad that connects and drops between two
        // allowed attempts is still recorded as seen this session.
        var connectedOrConnecting = 0
        for (mac in allowlist + inUseStableIds.mapNotNull { macFromStableId(it) }) {
            val device =
                runCatching { adapter.getRemoteDevice(mac) }
                    .onFailure { AppLog.w(TAG, "Could not resolve an allowlisted Bluetooth device", it) }
                    .getOrNull() ?: continue
            if (!isBonded(device)) {
                // Unpaired, perhaps to pair it again: a restart would interrupt that.
                droppedSinceMs -= mac
                continue
            }
            val state =
                if (connected != null && mac in connected) {
                    BluetoothProfile.STATE_CONNECTED
                } else {
                    runCatching { host.getConnectionState(device) }
                        .onFailure { AppLog.w(TAG, "Could not read HID connection state", it) }
                        .getOrNull()
                }
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedOrConnecting++
                    droppedSinceMs -= mac
                    if (mac in allowlist) {
                        seenThisSession += mac
                        restartFailed = false
                    }
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    connectedOrConnecting++
                    droppedSinceMs -= mac
                }
                BluetoothProfile.STATE_DISCONNECTED ->
                    if (mac in seenThisSession) droppedSinceMs.putIfAbsent(mac, now)
                // Unreadable: the wait starts again once it reads as disconnected.
                null -> droppedSinceMs -= mac
            }
        }
        // A controller nothing has recorded yet, such as one just picked up, would be cut off too.
        // Unreadable counts as connected: better no restart than cutting off a pad in play.
        if (connected == null || connected.isNotEmpty()) connectedOrConnecting++
        // A pad taken off its slot while down no longer counts.
        droppedSinceMs.keys.retainAll(allowlist)
        // Every drop gets its full wait: a pad that has been down longer must not cut short another's.
        val allConfirmed = droppedSinceMs.values.all { BluetoothBouncePolicy.isDropped(now, it) }
        val droppedSeen = if (allConfirmed) droppedSinceMs.size else 0
        val audioHolds = droppedSinceMs.isNotEmpty() && audioHolds(adapter, now)
        if (!BluetoothBouncePolicy.shouldBounce(connectedOrConnecting, droppedSeen) ||
            !BluetoothBouncePolicy.mayAttempt(now, lastAttemptElapsedMs, bouncesThisBoot)
        ) {
            return 0
        }
        if (audioHolds) {
            if (!loggedAudioHold) {
                loggedAudioHold = true
                AppLog.i(TAG, "Not bouncing Bluetooth for a dropped pad: an audio device is or was just connected")
            }
            return 0
        }
        loggedAudioHold = false
        if (!shell.isAvailable) {
            if (!loggedPserverUnavailable) {
                loggedPserverUnavailable = true
                AppLog.w(TAG, "PServer unavailable; cannot bounce Bluetooth for pads")
            }
            return 0
        }

        // One bounce per drop: these count again once they are next seen connected.
        seenThisSession -= droppedSinceMs.keys
        droppedSinceMs.clear()
        lastAttemptElapsedMs = now
        bouncesThisBoot++
        persistBounceCounters()
        // Saved before the adapter goes down: if this process dies, or the command is killed,
        // between disable and enable, the next start turns Bluetooth back on.
        prefs.edit().putBoolean(KEY_PENDING_ENABLE, true).commit()
        // The adapter takes a few seconds to come back; do not send a second enable meanwhile.
        lastPendingEnableMs = now
        AppLog.i(
            TAG,
            "Bouncing Bluetooth ($droppedSeen pad(s) dropped this session, none connected; " +
                "attempt $bouncesThisBoot/${BluetoothBouncePolicy.MAX_BOUNCES_PER_BOOT})",
        )
        // One PServer transaction: disable, wait for pads that are already on to be pageable, enable.
        // The marker is printed only if the enable ran and reported success: delivery alone says
        // neither.
        val output = shell.read(BOUNCE_COMMAND)
        if (output.lineSequence().none { it.trim() == BOUNCE_DONE }) {
            AppLog.w(TAG, "Bluetooth bounce did not complete")
            restartFailed = true
            return 0
        }
        restartFailed = false
        // Accepted is not on yet: [finishPendingEnable] drops the flag once the adapter reports it.
        return droppedSeen
    }

    /** Forget which pads were connected; call when the dock session ends. */
    fun endDockSession() {
        seenThisSession.clear()
        droppedSinceMs.clear()
        audioSeenMs = null
        sessionEnded = true
    }

    /** Restarting was turned off: a failed one is only worth saying while Bluetooth is still off. */
    fun dismissRestartFailure() {
        if (!prefs.getBoolean(KEY_PENDING_ENABLE, false)) restartFailed = false
    }

    /**
     * Turn Bluetooth back on if a bounce of ours was interrupted after disabling it. Safe to call
     * every tick: the flag clears once the adapter reports enabled, and the enable command is sent
     * at most once per [PENDING_ENABLE_RETRY_MS].
     */
    fun finishPendingEnable() {
        clearFailureOnceAPadIsBack()
        if (!prefs.getBoolean(KEY_PENDING_ENABLE, false)) return
        val adapter = adapterOrNull() ?: return
        if (adapter.isEnabled) {
            prefs.edit().remove(KEY_PENDING_ENABLE).commit()
            // Only when it was off: a bounce refused with Bluetooth on is still a failed one.
            if (foundOff) restartFailed = false
            foundOff = false
            return
        }
        foundOff = true
        val now = SystemClock.elapsedRealtime()
        if (lastPendingEnableMs != 0L && now - lastPendingEnableMs < PENDING_ENABLE_RETRY_MS) return
        lastPendingEnableMs = now
        AppLog.w(TAG, "Bluetooth still off after an interrupted bounce; enabling")
        restartFailed = true
        if (!shell.exec("cmd bluetooth_manager enable")) {
            AppLog.w(TAG, "PServer Bluetooth enable failed to deliver")
        }
    }

    // Said until the pad is back, which may happen while nothing is looking to restart for it.
    private fun clearFailureOnceAPadIsBack() {
        if (!restartFailed || !hasConnectPermission()) return
        val host = hidHost ?: return
        val allowlist = loadAllowlist()
        val back =
            runCatching { host.connectedDevices.orEmpty().any { normalizeMac(it.address) in allowlist } }
                .onFailure {
                    // Asked every tick while the failure stands.
                    if (!loggedBackUnreadable) AppLog.w(TAG, "Could not check whether the pad is back", it)
                    loggedBackUnreadable = true
                }
        if (back.getOrDefault(false)) restartFailed = false
    }

    /**
     * For Turn Off: finish an interrupted bounce now, ignoring the retry throttle, and wait for
     * the adapter. BLOCKS for up to [PENDING_ENABLE_WAIT_MS].
     */
    fun completePendingEnable(): UndoSystemChanges.BluetoothOutcome {
        if (!prefs.getBoolean(KEY_PENDING_ENABLE, false)) {
            // Turned off: a failed restart is no longer worth saying.
            restartFailed = false
            return UndoSystemChanges.BluetoothOutcome.NothingPending
        }
        val adapter = adapterOrNull() ?: return UndoSystemChanges.BluetoothOutcome.StillOff
        if (!adapter.isEnabled) {
            lastPendingEnableMs = SystemClock.elapsedRealtime()
            shell.exec("cmd bluetooth_manager enable")
            val deadline = lastPendingEnableMs + PENDING_ENABLE_WAIT_MS
            while (!adapter.isEnabled && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(PENDING_ENABLE_POLL_MS)
            }
        }
        if (!adapter.isEnabled) return UndoSystemChanges.BluetoothOutcome.StillOff
        prefs.edit().remove(KEY_PENDING_ENABLE).commit()
        restartFailed = false
        foundOff = false
        return UndoSystemChanges.BluetoothOutcome.Enabled
    }

    /** The persisted bounce state as one line, for the diagnostics report. No addresses. */
    fun bounceSummary(): String {
        val now = SystemClock.elapsedRealtime()
        val recordedBoot = prefs.getInt(KEY_BOOT_COUNT, BluetoothBouncePolicy.UNKNOWN_BOOT)
        // Resolved as a bounce would, without saving: counters from an earlier boot say nothing here.
        val (last, bounces) =
            BluetoothBouncePolicy.resolveCounters(
                now,
                prefs.getLong(KEY_LAST_ATTEMPT_ELAPSED, 0L),
                prefs.getInt(KEY_BOUNCES_THIS_BOOT, 0),
                recordedBoot,
                currentBoot,
            )
        val sinceLast = if (last > 0L) "${(now - last) / 1000}s ago" else "never"
        return "Bounces this boot: $bounces, last bounce: $sinceLast, " +
            "recorded boot: $recordedBoot " +
            "(now $currentBoot), pending enable: ${prefs.getBoolean(KEY_PENDING_ENABLE, false)}, " +
            "allowlisted pads: ${loadAllowlist().size}"
    }

    private fun restoreBounceCounters(nowElapsedMs: Long) {
        val storedLast = prefs.getLong(KEY_LAST_ATTEMPT_ELAPSED, 0L)
        val storedBounces = prefs.getInt(KEY_BOUNCES_THIS_BOOT, 0)
        val storedBoot = prefs.getInt(KEY_BOOT_COUNT, BluetoothBouncePolicy.UNKNOWN_BOOT)
        val (last, bounces) =
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs,
                storedLast,
                storedBounces,
                storedBoot,
                currentBoot,
            )
        if (last != lastAttemptElapsedMs || bounces != bouncesThisBoot || storedBoot != currentBoot) {
            lastAttemptElapsedMs = last
            bouncesThisBoot = bounces
            persistBounceCounters()
        }
    }

    // Synchronous: a bounce restarts the Bluetooth stack, and a counter lost to a process death
    // right after it would hand out another bounce.
    private fun persistBounceCounters() {
        prefs
            .edit()
            .putLong(KEY_LAST_ATTEMPT_ELAPSED, lastAttemptElapsedMs)
            .putInt(KEY_BOUNCES_THIS_BOOT, bouncesThisBoot)
            .putInt(KEY_BOOT_COUNT, currentBoot)
            .commit()
    }

    private fun readBootCount(): Int =
        runCatching { Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT) }
            .onFailure { AppLog.w(TAG, "Could not read the boot count", it) }
            .getOrDefault(BluetoothBouncePolicy.UNKNOWN_BOOT)

    private fun ensureHidProxy(
        adapter: BluetoothAdapter,
        session: Int,
    ) {
        synchronized(hidLock) {
            if (session != hidSession || hidHost != null || hidProxyRequested) {
                return
            }
            hidProxyRequested = true
        }
        // HID_HOST is not in the public SDK stubs; AOSP value is 4.
        val ok =
            runCatching {
                adapter.getProfileProxy(
                    appContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(
                            profile: Int,
                            proxy: BluetoothProfile,
                        ) {
                            if (profile != PROFILE_HID_HOST) return
                            synchronized(hidLock) {
                                if (session != hidSession) {
                                    runCatching { adapter.closeProfileProxy(PROFILE_HID_HOST, proxy) }
                                    return
                                }
                                hidHost = proxy
                            }
                            AppLog.i(TAG, "HID Host profile ready")
                        }

                        override fun onServiceDisconnected(profile: Int) {
                            if (profile == PROFILE_HID_HOST) {
                                synchronized(hidLock) {
                                    hidHost = null
                                    hidProxyRequested = false
                                }
                            }
                        }
                    },
                    PROFILE_HID_HOST,
                )
            }.getOrDefault(false)
        if (!ok) {
            synchronized(hidLock) {
                if (session == hidSession) hidProxyRequested = false
            }
            AppLog.w(TAG, "Could not bind HID Host profile")
        }
    }

    /**
     * Canonical MACs of every pad Android has paired, or null when that cannot be read: no
     * BLUETOOTH_CONNECT, Bluetooth off, or an empty list (which is also what a stack still starting
     * reports, so it is not trusted to mean "everything was forgotten").
     */
    @SuppressLint("MissingPermission")
    fun bondedMacs(): Set<String>? {
        if (!hasConnectPermission()) return null
        val adapter = adapterOrNull() ?: return null
        if (!adapter.isEnabled) return null
        return runCatching {
            adapter.bondedDevices
                .orEmpty()
                .mapNotNull { normalizeMac(it.address) }
                .toSet()
        }.onFailure { AppLog.w(TAG, "Could not read paired Bluetooth devices", it) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun loadAllowlist(): Set<String> =
        prefs.getStringSet(KEY_ALLOWLIST, emptySet())?.mapNotNull { normalizeMac(it) }?.toSet()
            ?: emptySet()

    private fun hasConnectPermission(): Boolean = appContext.mayUseBluetooth()

    @SuppressLint("MissingPermission")
    private fun isBonded(device: BluetoothDevice): Boolean {
        if (!hasConnectPermission()) return false
        return runCatching { device.bondState }
            .onFailure { AppLog.w(TAG, "Could not read bond state", it) }
            .getOrNull() == BluetoothDevice.BOND_BONDED
    }

    @SuppressLint("MissingPermission")
    private fun audioStates(adapter: BluetoothAdapter): List<Int?> =
        AUDIO_PROFILES.map { profile ->
            runCatching { adapter.getProfileConnectionState(profile) }
                .onFailure { AppLog.w(TAG, "Could not read an audio profile's state", it) }
                .getOrNull()
        }

    /** Whether headphones or speakers are connected, or went too recently to say they are gone. */
    private fun audioHolds(
        adapter: BluetoothAdapter,
        nowMs: Long,
    ): Boolean {
        if (BluetoothBouncePolicy.wouldCutAudio(audioStates(adapter)) || playsOverLeAudio()) audioSeenMs = nowMs
        return audioSeenMs?.let { !BluetoothBouncePolicy.isDropped(nowMs, it) } ?: false
    }

    /** Asked of the audio system too, which lists what is connected whatever Bluetooth reports for LE Audio. */
    private fun playsOverLeAudio(): Boolean {
        val outputs =
            appContext.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.orEmpty().any { it.type in LE_AUDIO_OUTPUTS }
    }

    private fun adapterOrNull(): BluetoothAdapter? = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    fun close() {
        val proxy: BluetoothProfile?
        synchronized(hidLock) {
            hidSession++
            hidProxyRequested = false
            proxy = hidHost
            hidHost = null
        }
        val adapter = adapterOrNull() ?: return
        if (proxy == null) return
        runCatching { adapter.closeProfileProxy(PROFILE_HID_HOST, proxy) }
            .onFailure { AppLog.w(TAG, "Could not close HID Host profile", it) }
    }

    companion object {
        private const val TAG = "BondedGamepadReconnect"
        private const val PREFS = "known_bt_pads"
        private const val KEY_ALLOWLIST = "allowlist_macs"
        private const val KEY_LAST_ATTEMPT_ELAPSED = "last_bounce_elapsed"
        private const val KEY_BOUNCES_THIS_BOOT = "bounces_this_boot"
        private const val KEY_BOOT_COUNT = "bounce_boot_count"
        private const val KEY_PENDING_ENABLE = "pending_enable"
        private const val PENDING_ENABLE_RETRY_MS = 10_000L
        private const val PENDING_ENABLE_WAIT_MS = 10_000L
        private const val PENDING_ENABLE_POLL_MS = 250L
        private const val PROFILE_HID_HOST = 4

        // An Android without one of the newer profiles reports it as disconnected.
        @SuppressLint("InlinedApi")
        private val AUDIO_PROFILES =
            listOf(
                BluetoothProfile.A2DP,
                BluetoothProfile.HEADSET,
                BluetoothProfile.HEARING_AID,
                BluetoothProfile.LE_AUDIO,
            )

        @SuppressLint("InlinedApi")
        private val LE_AUDIO_OUTPUTS = setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)

        // Longer than any wait between two ticks that read the pads.
        private const val MAX_READ_GAP_MS = 20_000L
        private const val BOUNCE_DONE = "bounce-done"
        private const val BOUNCE_COMMAND =
            "cmd bluetooth_manager disable; sleep 2; cmd bluetooth_manager enable && echo $BOUNCE_DONE"

        // Fallback ids such as `2022:3001/name/pad/2` or a phys path can also hold 12 hex digits.
        private val MAC_SHAPE = Regex("[0-9a-f]{2}([:-]?[0-9a-f]{2}){5}", RegexOption.IGNORE_CASE)

        /** `uniq/e4:17:…` or a raw MAC → canonical `AA:BB:…` or null. */
        fun macFromStableId(stableId: String?): String? {
            if (stableId.isNullOrBlank()) return null
            val raw = stableId.removePrefix("uniq/").trim()
            if (!MAC_SHAPE.matches(raw)) return null
            return normalizeMac(raw)
        }

        fun normalizeMac(value: String): String? {
            val hex = value.lowercase().replace(Regex("[^0-9a-f]"), "")
            if (hex.length != 12) return null
            return hex.chunked(2).joinToString(":") { it.uppercase() }
        }
    }
}

/** Android 12 and later ask the user before an app may talk to paired devices. */
internal fun Context.mayUseBluetooth(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
