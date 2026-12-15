package com.odininputmirror.data

/**
 * Pure guards for [BondedGamepadReconnecter]: rate limit and per-boot bounce cap.
 * Kept free of Android Bluetooth APIs so JVM tests can cover the decision.
 */
object BluetoothBouncePolicy {
    const val MIN_INTERVAL_MS = 45_000L
    const val MAX_BOUNCES_PER_BOOT = 3

    /**
     * Whether a bounce may be attempted at [nowElapsedMs].
     * When [storedLastAttemptElapsedMs] is greater than [nowElapsedMs], a reboot happened and the
     * bounce counter resets.
     */
    fun resolveCounters(
        nowElapsedMs: Long,
        storedLastAttemptElapsedMs: Long,
        storedBouncesThisBoot: Int,
    ): Pair<Long, Int> {
        if (storedLastAttemptElapsedMs > nowElapsedMs) {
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
        if (nowElapsedMs - lastAttemptElapsedMs < minIntervalMs) return false
        return true
    }

    /**
     * Bounce only when every allowlisted pad we could read is HID-disconnected.
     * One pad on and another off must not restart the adapter — that drops the live pad.
     */
    fun shouldBounce(connectedOrConnecting: Int, disconnected: Int): Boolean =
        connectedOrConnecting == 0 && disconnected > 0
}
