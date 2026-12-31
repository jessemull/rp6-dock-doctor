package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The blocking notices: each reason the app cannot run, and settings from a newer version. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MirrorDialogsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var status by mutableStateOf(PrivilegedServiceStatus.Absent)

    @Test
    fun eachServiceProblemHasItsOwnTitleAndReason() {
        compose.setContent { DockDoctorTheme { UnsupportedDeviceDialog(status) } }
        listOf(
            PrivilegedServiceStatus.Absent to "Unsupported Device",
            PrivilegedServiceStatus.AccessDenied to "Access Denied",
            PrivilegedServiceStatus.Unresponsive to "Service Not Responding",
        ).forEach { (problem, title) ->
            status = problem
            compose.waitForIdle()
            compose.onNodeWithText(title).assertExists()
            compose.onNodeWithText(problem.userMessage(compose.activity)).assertExists()
        }
    }

    @Test
    fun resetSettingsCallsTheReset() {
        var resets = 0
        compose.setContent { DockDoctorTheme { SettingsTooNewDialog(busy = false) { resets++ } } }

        compose.onNodeWithText("Settings From a Newer Version").assertExists()
        compose.onNodeWithText("Reset Settings").performClick()

        assertEquals(1, resets)
    }

    @Test
    fun aResetUnderWaySaysSoAndCannotBePressedAgain() {
        var resets = 0
        compose.setContent { DockDoctorTheme { SettingsTooNewDialog(busy = true) { resets++ } } }

        compose.onNodeWithText("Reset Settings").assertDoesNotExist()
        compose.onNodeWithText("Resetting…").assertIsNotEnabled().performClick()

        assertEquals(0, resets)
    }

    @Test
    fun aFailedResetIsSaidInTheDialog() {
        compose.setContent {
            DockDoctorTheme { SettingsTooNewDialog(busy = false, error = "Could not reset.") {} }
        }

        compose.onNodeWithText("Could not reset.").assertExists()
    }
}
