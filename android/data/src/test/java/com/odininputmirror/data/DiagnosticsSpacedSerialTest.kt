package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiagnosticsSpacedSerialTest {
    @Test
    fun aSerialWithSpacesIsMaskedWholeWithNoProcEntryForIt() {
        val masked = DiagnosticsReport.maskAddresses("slots=[uniq/AB 12345, ] favorite=uniq/ab 12345")

        assertFalse(masked.contains("12345"))
        val token = masked.substringAfter("slots=[").substringBefore(",")
        assertEquals("slots=[$token, ] favorite=$token", masked)
    }
}
