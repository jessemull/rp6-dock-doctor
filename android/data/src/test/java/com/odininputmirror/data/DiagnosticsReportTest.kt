package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsReportTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun masksMacAddressesIrreversibly() {
        val masked = DiagnosticsReport.maskAddresses("U: Uniq=e4:17:d8:12:34:56\nP: Phys=AA:BB:CC:01:02:03")

        assertFalse(masked.contains("12:34:56"))
        assertFalse(masked.contains("01:02:03"))
        assertFalse(masked.contains("e4:17:d8"))
        assertFalse(masked.contains("AA:BB:CC"))
        assertTrue(masked.contains("Uniq=#"))
        assertTrue(masked.contains("Phys=#"))
    }

    @Test
    fun theSameAddressHashesOnceAcrossUniqPhysAndStableId() {
        val mac = "e4:17:d8:12:34:56"
        val masked = DiagnosticsReport.maskAddresses("Uniq=$mac pad $mac uniq/$mac uniq/e4aa8fa3ba")

        assertFalse(masked.contains(mac))
        assertFalse(masked.contains("e4aa8fa3ba"))
        val hashes = Regex("#([0-9a-f]+)").findAll(masked).map { it.groupValues[1] }.toList()
        assertEquals(4, hashes.size)
        assertEquals(hashes[0], hashes[1])
        assertEquals(hashes[0], hashes[2])
        assertTrue(hashes[3] != hashes[0])
    }

    @Test
    fun theSameAddressMasksTheSameWayWhateverItsCase() {
        val masked =
            DiagnosticsReport
                .maskAddresses("e4:17:d8:12:34:56 E4:17:D8:12:34:56 e4:17:d8:12:34:57")
                .split(" ")

        assertEquals(masked[0], masked[1])
        assertTrue(masked[0] != masked[2])
    }

    @Test
    fun leavesTextWithoutAddressesAlone() {
        val text = "I: Bus=0003 Vendor=2020 Product=0111 Version=0110\nB: KEY=7fdb000000000000 0 0 0 0"

        assertEquals(text, DiagnosticsReport.maskAddresses(text))
    }

    @Test
    fun heartbeatSummaryReportsAgeGenerationAndProtocol() {
        val text = "4242\nformat 1\nprotocol 3\ngeneration 17\ncapabilities rumble capture\n"

        assertEquals(
            "Heartbeat: 12s old, generation 17, protocol 3, format 1, capabilities capture rumble",
            DiagnosticsReport.heartbeatSummary(text, ageMs = 12_500),
        )
        assertEquals("Heartbeat: none", DiagnosticsReport.heartbeatSummary(null, null))
    }

    @Test
    fun aSerialWithSpacesIsMaskedWhole() {
        val masked = DiagnosticsReport.maskAddresses("U: Uniq=AB 12 CD\nstableId=uniq/ab 12 cd, next")

        assertFalse(masked.contains("12"))
        assertFalse(masked.contains("CD", ignoreCase = true))
    }

    @Test
    fun appLogKeepsLinesAndForgetsThemOnClear() {
        AppLog.init(temp.newFolder("logs"))
        AppLog.i("Test", "first line")
        AppLog.w("Test", "second line", IllegalStateException("boom"))

        val text = AppLog.read()
        assertTrue(text.contains("I Test: first line"))
        assertTrue(text.contains("W Test: second line [IllegalStateException: boom]"))

        AppLog.clear()
        assertEquals("", AppLog.read())
    }
}
