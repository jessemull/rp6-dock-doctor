package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class NotificationAccessTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theStateIsReadOnceOnOpeningAndOncePerReturn() {
        val reads = AtomicInteger()
        var shown: AppNotificationState? = null
        compose.setContent {
            val state by rememberAppNotificationState {
                if (reads.incrementAndGet() == 1) AppNotificationState.TurnedOff else AppNotificationState.Allowed
            }
            shown = state
        }
        compose.waitUntil { shown == AppNotificationState.TurnedOff }
        compose.waitForIdle()
        assertEquals(1, reads.get())

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntil { shown == AppNotificationState.Allowed }
        assertEquals(2, reads.get())
    }
}
