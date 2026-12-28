package com.odininputmirror

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ServiceSilentNoticeTest {
    @Test
    fun theNoticeLeftOnGivingUpCanBeSwipedAwayAndSaysWhy() {
        val context = RuntimeEnvironment.getApplication()
        val text = context.getString(R.string.notification_stopped_service_silent)

        val notice = noticeNotification(context, context.getString(R.string.app_name), text)

        assertEquals(0, notice.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR))
        assertEquals(text, notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(
            "RP6 Dock Doctor stopped because the Retroid isn't responding. Open the app to try again.",
            text,
        )
    }
}
