package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class UnsupportedDeviceReportTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(SettingsUiState())
    private val calls = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            DockDoctorTheme {
                UnsupportedDeviceDialog(PrivilegedServiceStatus.Absent) {
                    ReportActions(settings, onShare = { calls += "share" }, onSave = { calls += "save" })
                }
            }
        }

    @Test
    fun aReportCanBeSharedAndSavedFromTheNotice() {
        show()

        compose.onNodeWithText("Share Report").performClick()
        compose.onNodeWithText("Save Report").performClick()

        assertEquals(listOf("share", "save"), calls)
    }

    @Test
    fun theOutcomeIsSaidInTheNotice() {
        show()
        settings = SettingsUiState(working = true)
        compose.onNode(hasClickAction() and hasText("Save Report")).assertIsNotEnabled()

        settings = SettingsUiState(result = "Could not save the report.", resultIsError = true)

        compose.onNodeWithText("Could not save the report.").assertExists()
    }
}
