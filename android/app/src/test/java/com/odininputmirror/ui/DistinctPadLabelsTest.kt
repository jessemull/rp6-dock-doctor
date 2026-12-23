package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DistinctPadLabelsTest {
    @Test
    fun samePadsWithDifferentAddressEndsShowTheShortTag() {
        val labels =
            distinctPadLabels(
                listOf(
                    "uniq/e4:17:d8:8f:f6:82" to "8BitDo N30 Pro 2",
                    "uniq/e4:17:d8:c5:09:7d" to "8BitDo N30 Pro 2",
                ),
            )

        assertEquals("8BitDo N30 Pro 2 (F6:82)", labels["uniq/e4:17:d8:8f:f6:82"])
        assertEquals("8BitDo N30 Pro 2 (09:7D)", labels["uniq/e4:17:d8:c5:09:7d"])
    }

    @Test
    fun addressesEndingAlikeShowMoreOfTheAddressInsteadOfNumbers() {
        val labels =
            distinctPadLabels(
                listOf(
                    "uniq/e4:17:d8:8f:09:7d" to "8BitDo N30 Pro 2",
                    "uniq/e4:17:d8:c5:09:7d" to "8BitDo N30 Pro 2",
                ),
            )

        assertEquals("8BitDo N30 Pro 2 (8F:09:7D)", labels["uniq/e4:17:d8:8f:09:7d"])
        assertEquals("8BitDo N30 Pro 2 (C5:09:7D)", labels["uniq/e4:17:d8:c5:09:7d"])
    }

    @Test
    fun padsWithNoAddressAreNumbered() {
        val labels =
            distinctPadLabels(
                listOf(
                    "2022:3001/name/pad" to "Pad",
                    "2022:3001/name/pad" to "Pad",
                    "1234:0001/phys/usb-1" to "Pad",
                ),
            )

        assertEquals("Pad (#1)", labels["2022:3001/name/pad"])
        assertEquals("Pad (#2)", labels["1234:0001/phys/usb-1"])
    }
}
