package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DistinctPadLabelsTest {
    @Test
    fun samePadsWithDifferentAddressEndsShowTheShortTag() {
        val labels =
            distinctPadLabels(
                listOf(
                    "uniq/aa:bb:cc:11:00:02" to "8BitDo N30 Pro 2",
                    "uniq/aa:bb:cc:22:00:01" to "8BitDo N30 Pro 2",
                ),
            )

        assertEquals("8BitDo N30 Pro 2 (00:02)", labels["uniq/aa:bb:cc:11:00:02"])
        assertEquals("8BitDo N30 Pro 2 (00:01)", labels["uniq/aa:bb:cc:22:00:01"])
    }

    @Test
    fun addressesEndingAlikeShowMoreOfTheAddressInsteadOfNumbers() {
        val labels =
            distinctPadLabels(
                listOf(
                    "uniq/aa:bb:cc:11:00:01" to "8BitDo N30 Pro 2",
                    "uniq/aa:bb:cc:22:00:01" to "8BitDo N30 Pro 2",
                ),
            )

        assertEquals("8BitDo N30 Pro 2 (11:00:01)", labels["uniq/aa:bb:cc:11:00:01"])
        assertEquals("8BitDo N30 Pro 2 (22:00:01)", labels["uniq/aa:bb:cc:22:00:01"])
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
