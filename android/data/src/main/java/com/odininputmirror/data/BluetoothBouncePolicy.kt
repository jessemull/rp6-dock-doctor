package com.odininputmirror.data

import android.bluetooth.BluetoothProfile

/**
 * Pure guards for [BondedGamepadReconnecter]: rate limit, per-boot bounce cap, and which pads may
 * cause a bounce. Takes plain values, so JVM tests can cover the decision.
 */
object BluetoothBouncePolicy {
    const val MIN_INTERVAL_MS = 45_000L
    const val MAX_BOUNCES_PER_BOOT = 3

    /** How long a pad must stay disconnected before it counts as dropped: many come back by themselves. */
    const val DROP_CONFIRM_MS = 12_000L

    /** Boot count when it could not be read; falls back to the elapsed-time check alone. */
    const val UNKNOWN_BOOT = -1

    /**
     * The counters to use now. They reset on a new boot: when the stored boot count differs from
     * [currentBoot], or, when either boot count is unknown, when the stored attempt time is later
     * than [nowElapsedMs] (elapsed time restarts at boot).
     */
    fun resolveCounters(
        nowElapsedMs: Long,
        storedLastAttemptElapsedMs: Long,
        storedBouncesThisBoot: Int,
        storedBoot: Int = UNKNOWN_BOOT,
        currentBoot: Int = UNKNOWN_BOOT,
    ): Pair<Long, Int> {
        val bootsKnown = storedBoot != UNKNOWN_BOOT && currentBoot != UNKNOWN_BOOT
        val newBoot = if (bootsKnown) storedBoot != currentBoot else storedLastAttemptElapsedMs > nowElapsedMs
        if (newBoot) {
            return 0L to 0
        }
        return storedLastAttemptElapsedMs to storedBouncesThisBoot.coerceAtLeast(0)
    }

    fun mayAttempt(
        nowElapsedMs: Long,
        lastAttemptElapsedMs: Long,
        bouncesThisBoot: Int,
        minIntervalMs: Long = MIN_INTERVAL_MS,
        maxBouncesPerBoot: Int = MAX_BOUNCES_PER_BOOT,
    ): Boolean {
        if (bouncesThisBoot >= maxBouncesPerBoot) return false
        // With no attempt yet (0) this is also a quiet period right after boot.
        if (nowElapsedMs - lastAttemptElapsedMs < minIntervalMs) return false
        return true
    }

    /** Whether a pad disconnected since [disconnectedSinceMs] has been gone long enough to act on. */
    fun isDropped(
        nowElapsedMs: Long,
        disconnectedSinceMs: Long,
    ): Boolean = nowElapsedMs - disconnectedSinceMs >= DROP_CONFIRM_MS

    /**
     * Bounce only when no controller is connected or connecting, and at least one pad that dropped
     * was connected earlier in this dock session. A pad that was off when docking was never seen. One
     * switched off later looks like a drop and gets one bounce, which cannot bring it back. One pad
     * on and another off must not restart the adapter, since that drops the live pad.
     */
    fun shouldBounce(
        connectedOrConnecting: Int,
        droppedSeenThisSession: Int,
    ): Boolean = connectedOrConnecting == 0 && droppedSeenThisSession > 0

    /**
     * Whether a bounce would cut off headphones or speakers, from the connection state of each audio
     * profile. Null is one that could not be read, and counts as connected. Android 13 mostly reports
     * such a one as disconnected instead, which cannot be told apart.
     */
    fun wouldCutAudio(audioStates: Collection<Int?>): Boolean =
        audioStates.any { it != BluetoothProfile.STATE_DISCONNECTED }
}
