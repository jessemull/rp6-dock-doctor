package com.odininputmirror

import android.app.NotificationManager
import com.odininputmirror.domain.supervisor.SupervisorWatchdog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StallWatchTest {
    @Test
    fun aTickThatStopsReturningIsReportedOnceAndSoIsItsEnd() =
        runTest {
            var tickStartedAt = 0L
            var supervising = true
            val events = mutableListOf<String>()
            val watch =
                launch {
                    watchForStalls(
                        isSupervising = { supervising },
                        uptimeMs = { testScheduler.currentTime },
                        tickStartedAtMs = { tickStartedAt },
                        onStalled = { events += "stalled" },
                        onResumed = { events += "resumed" },
                    )
                }

            advanceTimeBy(SupervisorWatchdog.STALL_MS * 3)
            assertEquals(listOf("stalled"), events)

            tickStartedAt = testScheduler.currentTime
            advanceTimeBy(SupervisorWatchdog.CHECK_MS + 1)
            assertEquals(listOf("stalled", "resumed"), events)

            supervising = false
            advanceTimeBy(SupervisorWatchdog.CHECK_MS + 1)
            assertEquals(true, watch.isCompleted)
        }

    @Test
    fun theServiceReportsAStallOnBothNotificationsAndClearsTheNotice() {
        val controller = Robolectric.buildService(InputMirrorSupervisorService::class.java).create()
        val service = controller.get()
        val notifications = shadowOf(service.getSystemService(NotificationManager::class.java))
        val stuck = service.getString(R.string.notification_rp6_dock_doctor_is_stuck)

        service.onStalled(150)

        assertEquals(
            stuck,
            notifications.allNotifications
                .map { it.extras.getCharSequence("android.title").toString() }
                .single { it == stuck },
        )
        assertEquals(R.string.notification_forwarding_error_open_the_app, MirrorStateStore.problem.value)

        service.onStallEnded()

        assertNull(notifications.allNotifications.firstOrNull { it.extras.getCharSequence("android.title") == stuck })
        controller.destroy()
    }
}
