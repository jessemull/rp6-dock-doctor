package com.odininputmirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BluetoothEventLogTest {
    @Test
    fun `an event names the action, the masked pad and its numbers`() {
        val line =
            BluetoothEventLog.line(
                "android.bluetooth.device.action.ACL_DISCONNECTED",
                "AA:BB:CC:DD:EE:FF",
                listOf("TRANSPORT" to 1),
            )

        assertFalse(line.contains("DD:EE", ignoreCase = true))
        assertEquals(
            "device.action.ACL_DISCONNECTED ${maskUniqIds("uniq/aa:bb:cc:dd:ee:ff")} TRANSPORT=1",
            line,
        )
    }

    @Test
    fun `an adapter event has no pad`() {
        val line = BluetoothEventLog.line("android.bluetooth.adapter.action.STATE_CHANGED", null, listOf("STATE" to 12))

        assertEquals("adapter.action.STATE_CHANGED STATE=12", line)
    }
}
