package com.odininputmirror

import android.app.Application
import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NoticeNotificationTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun aNoticeCanBeReadWholeAndOpensTheApp() {
        val text = "First problem.\nSecond problem."

        val notice = noticeNotification(context, "Title", text)

        assertEquals(text, notice.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertNotNull(notice.contentIntent)
    }
}
