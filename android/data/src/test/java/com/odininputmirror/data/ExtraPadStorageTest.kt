package com.odininputmirror.data

import com.odininputmirror.domain.model.ExtraPadSlot
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtraPadStorageTest {
    @Test
    fun roundTrip() {
        val pads =
            listOf(
                ExtraPadSlot(
                    slot = 2,
                    source = "/dev/input/event10",
                    hideNodes = listOf("/dev/input/event11"),
                    sourceStableId = "uniq/aa:bb:cc:dd:ee:ff",
                ),
                ExtraPadSlot(slot = 3, source = "/dev/input/event12", sourceStableId = "uniq/serial"),
            )
        val decoded = decodeStartedExtraPads(encodeStartedExtraPads(pads))
        assertEquals(pads, decoded)
    }
}
