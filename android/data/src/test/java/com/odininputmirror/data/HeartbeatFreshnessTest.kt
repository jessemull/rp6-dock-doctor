package com.odininputmirror.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HeartbeatFreshnessTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aBeatWrittenJustBeforeTheReadIsFresh() {
        val file = temp.newFile()
        var clock = 1_000L
        file.writeText("${clock}\nprotocol 7\n")

        // The clock is asked only after the file is read, so no beat in it can be ahead.
        val fresh =
            isBeating(file) {
                file.delete()
                clock
            }

        assertTrue(fresh)
    }

    @Test
    fun aStampFromBeforeARebootOrLongAgoIsStale() {
        val file = temp.newFile()
        file.writeText("90000\n")

        assertFalse(isBeating(file) { 89_999 })
        assertTrue(isBeating(file) { 90_000 + HEARTBEAT_STALE_MS })
        assertFalse(isBeating(file) { 90_001 + HEARTBEAT_STALE_MS })
    }

    @Test
    fun aMissingOrEmptyFileIsNotBeating() {
        val file = temp.newFile()

        assertFalse(isBeating(file) { 0 })
        file.delete()
        assertFalse(isBeating(file) { 0 })
    }
}
