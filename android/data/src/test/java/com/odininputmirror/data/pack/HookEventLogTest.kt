package com.odininputmirror.data.pack

import org.junit.Assert.assertTrue
import org.junit.Test

class HookEventLogTest {
    @Test
    fun anEventIsStampedWithItsDateSoItOrdersAgainstTheAppLog() {
        HookEventLog.clear()

        HookEventLog.record("notify: hello")

        val entry = HookEventLog.snapshot().single()
        assertTrue(entry, entry.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2} notify: hello")))
    }
}
