package com.odininputmirror.data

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
        assertEquals("E4:17:D8:12:34:56", BondedGamepadReconnecter.macFromStableId("uniq/e4:17:d8:12:34:56"))
        assertEquals("E4:17:D8:12:34:56", BondedGamepadReconnecter.macFromStableId("E4-17-D8-12-34-56"))
        assertNull(BondedGamepadReconnecter.macFromStableId("uniq/e4aa8fa3ba"))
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
    fun shouldBounceOnlyWhenEveryAllowlistedPadIsDisconnected() {
        assertTrue(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, disconnected = 1))
        assertTrue(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, disconnected = 2))
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 1, disconnected = 1))
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 2, disconnected = 0))
        assertFalse(BluetoothBouncePolicy.shouldBounce(connectedOrConnecting = 0, disconnected = 0))
    }
}
