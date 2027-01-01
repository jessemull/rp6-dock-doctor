package com.odininputmirror.data

import android.bluetooth.BluetoothProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothBouncePolicyTest {
    @Test
    fun mayAttemptAllowsABounceOnceBootIntervalHasPassed() {
        assertTrue(
            BluetoothBouncePolicy.mayAttempt(
                nowElapsedMs = BluetoothBouncePolicy.MIN_INTERVAL_MS,
                lastAttemptElapsedMs = 0L,
                bouncesThisBoot = 0,
            ),
        )
    }

    @Test
    fun mayAttemptRejectsABounceInTheFirstIntervalAfterBoot() {
        assertFalse(
            BluetoothBouncePolicy.mayAttempt(nowElapsedMs = 1_000L, lastAttemptElapsedMs = 0L, bouncesThisBoot = 0),
        )
    }

    @Test
    fun mayAttemptRejectsABounceInsideTheInterval() {
        val now = 100_000L
        assertFalse(
            BluetoothBouncePolicy.mayAttempt(
                nowElapsedMs = now,
                lastAttemptElapsedMs = now - BluetoothBouncePolicy.MIN_INTERVAL_MS + 1,
                bouncesThisBoot = 1,
            ),
        )
    }

    @Test
    fun mayAttemptAllowsABounceOnceTheIntervalHasElapsed() {
        val now = 100_000L
        assertTrue(
            BluetoothBouncePolicy.mayAttempt(
                nowElapsedMs = now,
                lastAttemptElapsedMs = now - BluetoothBouncePolicy.MIN_INTERVAL_MS,
                bouncesThisBoot = 1,
            ),
        )
    }

    @Test
    fun mayAttemptStopsAtThePerBootCap() {
        assertFalse(
            BluetoothBouncePolicy.mayAttempt(
                nowElapsedMs = 1_000_000L,
                lastAttemptElapsedMs = 0L,
                bouncesThisBoot = BluetoothBouncePolicy.MAX_BOUNCES_PER_BOOT,
            ),
        )
    }

    @Test
    fun resolveCountersResetsAfterAReboot() {
        assertEquals(
            0L to 0,
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs = 1_000L,
                storedLastAttemptElapsedMs = 50_000L,
                storedBouncesThisBoot = 3,
            ),
        )
    }

    @Test
    fun resolveCountersKeepsCountsWithinTheSameBoot() {
        assertEquals(
            4_000L to 2,
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs = 10_000L,
                storedLastAttemptElapsedMs = 4_000L,
                storedBouncesThisBoot = 2,
            ),
        )
    }

    @Test
    fun macFromStableIdReadsUniqAndRawMacs() {
        assertEquals("AA:BB:CC:12:34:56", BondedGamepadReconnecter.macFromStableId("uniq/aa:bb:cc:12:34:56"))
        assertEquals("AA:BB:CC:12:34:56", BondedGamepadReconnecter.macFromStableId("AA-BB-CC-12-34-56"))
        assertNull(BondedGamepadReconnecter.macFromStableId("uniq/aabbccdd01"))
        assertNull(BondedGamepadReconnecter.macFromStableId(null))
        assertNull(BondedGamepadReconnecter.macFromStableId("  "))
    }

    @Test
    fun macFromStableIdRejectsFallbackIdsThatHoldTwelveHexDigits() {
        assertNull(BondedGamepadReconnecter.macFromStableId("2022:3001/input/1234"))
        assertNull(BondedGamepadReconnecter.macFromStableId("057e:2009/phys/usb-1.2/input0"))
        assertNull(BondedGamepadReconnecter.macFromStableId("2022:3001/name/8bitdo n30 pro 2/2"))
    }

    @Test
    fun resolveCountersResetsOnANewBootThatRanLongerThanTheLastAttempt() {
        // Elapsed time alone misses this: the new boot is already past the stored attempt time.
        assertEquals(
            0L to 0,
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs = 900_000L,
                storedLastAttemptElapsedMs = 300_000L,
                storedBouncesThisBoot = 3,
                storedBoot = 41,
                currentBoot = 42,
            ),
        )
    }

    @Test
    fun resolveCountersKeepsCountsWhenTheBootCountMatches() {
        assertEquals(
            300_000L to 2,
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs = 900_000L,
                storedLastAttemptElapsedMs = 300_000L,
                storedBouncesThisBoot = 2,
                storedBoot = 42,
                currentBoot = 42,
            ),
        )
    }

    @Test
    fun resolveCountersFallsBackToElapsedTimeWhenTheBootCountIsUnknown() {
        assertEquals(
            0L to 0,
            BluetoothBouncePolicy.resolveCounters(
                nowElapsedMs = 1_000L,
                storedLastAttemptElapsedMs = 50_000L,
                storedBouncesThisBoot = 3,
                storedBoot = BluetoothBouncePolicy.UNKNOWN_BOOT,
                currentBoot = 42,
            ),
        )
    }

    @Test
    fun shouldBounceOnlyWhenNothingIsConnectedAndASeenPadDropped() {
        assertTrue(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, droppedSeenThisSession = 1))
        assertTrue(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, droppedSeenThisSession = 2))
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 1, droppedSeenThisSession = 1))
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 2, droppedSeenThisSession = 0))
        // Allowlisted pads that are off and were never connected this dock session.
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, droppedSeenThisSession = 0))
    }

    @Test
    fun audioIsSafeOnlyWhenEveryProfileReadsAsDisconnected() {
        val off = BluetoothProfile.STATE_DISCONNECTED
        assertFalse(BluetoothBouncePolicy.wouldCutAudio(listOf(off, off)))
        assertTrue(BluetoothBouncePolicy.wouldCutAudio(listOf(off, BluetoothProfile.STATE_CONNECTED)))
        assertTrue(BluetoothBouncePolicy.wouldCutAudio(listOf(BluetoothProfile.STATE_CONNECTING, off)))
        assertTrue(BluetoothBouncePolicy.wouldCutAudio(listOf(off, null)))
    }
}
