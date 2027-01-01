package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class ExtrasProblemTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aFailedRestoreIsShownOnTheExtrasTab() {
        show(PackProblem.RestoreFailed)

        compose.onNodeWithText("System extras need attention", substring = true).assertExists()
    }

    @Test
    fun aFailedRestoreWhileDockedDoesNotSayToTurnTheAppOn() {
        show(PackProblem.RestoreFailedWhileDocked)

        compose.onNodeWithText("tries again every minute", substring = true).assertExists()
    }

    private fun show(problem: PackProblem) {
        compose.setContent {
            DockDoctorTheme {
                ExtrasPane(
                    dockPad = DockPadSettingsUiState(),
                    busy = false,
                    problems = listOf(problem),
                    onSystemExtrasMaster = {},
                    onToggleSystemExtra = { _, _ -> },
                    onSystemExtraChoice = { _, _ -> },
                    onSystemExtraNumber = { _, _ -> },
                )
            }
        }
    }
}
