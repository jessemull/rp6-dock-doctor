package com.odininputmirror.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShowOnceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aMessageIsShownOnceThenCleared() {
        var message by mutableStateOf<String?>("Could not save that setting.")
        var shown = 0
        val host = SnackbarHostState()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box {
                SnackbarHost(host)
                ShowOnce(message, host) {
                    shown++
                    message = null
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Could not save that setting.").assertIsDisplayed()

        compose.mainClock.autoAdvance = true
        compose.waitUntil(timeoutMillis = 15_000) { message == null }
        assertNull(message)
        assertEquals(1, shown)

        // The same words again are a new message, not a duplicate to skip.
        compose.runOnIdle {
            message = "Could not save that setting."
            Snapshot.sendApplyNotifications()
        }
        compose.waitUntil(timeoutMillis = 15_000) { shown == 2 }
        assertNull(message)
    }
}
