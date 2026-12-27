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
                    sourceGuid = "000000000000301b0000000000002dc8",
                ),
                ExtraPadSlot(slot = 3, source = "/dev/input/event12", sourceStableId = "uniq/serial"),
            )
        val decoded = decodeStartedExtraPads(encodeStartedExtraPads(pads))
        assertEquals(pads, decoded)
    }

    @Test
    fun blankAndDamagedLinesAreDropped() {
        assertEquals(emptyList<ExtraPadSlot>(), decodeStartedExtraPads(null))
        assertEquals(emptyList<ExtraPadSlot>(), decodeStartedExtraPads("  \n"))
        val decoded =
            decodeStartedExtraPads(
                "\nnot-a-slot\t/dev/input/event10\n2\n3\t/dev/input/event12\t\tuniq/ok\nx\t/dev/input/event13",
            )
        assertEquals(
            listOf(ExtraPadSlot(slot = 3, source = "/dev/input/event12", sourceStableId = "uniq/ok")),
            decoded,
        )
    }
}
