package com.odininputmirror

import androidx.test.core.app.ApplicationProvider
import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PadNoticeTextTest {
    @Test
    fun `up to two notices are each named`() {
        assertEquals("Blue Xbox connected as Player 1", text(Notice.Joined("Blue Xbox", 1)))
        assertEquals(
            "Blue Xbox disconnected\nRed Xbox connected as Player 2",
            text(Notice.Left("Blue Xbox"), Notice.Joined("Red Xbox", 2)),
        )
    }

    @Test
    fun `more than two are counted, and never take a third line`() {
        assertEquals(
            "3 controllers connected",
            text(Notice.Joined("A", 1), Notice.Joined("B", 2), Notice.Joined("C", 3)),
        )
        assertEquals("3 controllers disconnected", text(Notice.Left("A"), Notice.Left("B"), Notice.Left("C")))
        assertEquals(
            "A disconnected\n2 controllers connected",
            text(Notice.Left("A"), Notice.Joined("B", 2), Notice.Joined("C", 3)),
        )
    }

    @Test
    fun `a low battery is named with its level`() {
        assertEquals("Blue Xbox battery low (15%)", text(Notice.Low("Blue Xbox", 15)))
    }

    @Test
    fun `the log names no controller`() {
        assertEquals(
            listOf("joined", "left", "battery low"),
            listOf(Notice.Joined("A", 1), Notice.Left("B"), Notice.Low("C", 9)).map { it.logWord() },
        )
    }

    private fun text(vararg notices: Notice) = notices.toList().toastText(ApplicationProvider.getApplicationContext())
}
