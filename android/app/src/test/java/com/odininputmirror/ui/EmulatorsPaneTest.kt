package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.odininputmirror.data.pack.AutoCloseApp
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EmulatorsPaneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var added by mutableStateOf(emptyList<String>())

    @Test
    fun eachButtonInTheAppListNamesItsApp() {
        val apps = listOf(AutoCloseApp("org.a.one", "PPSSPP"), AutoCloseApp("org.a.two", "RetroArch"))
        compose.setContent {
            DockDoctorTheme {
                EmulatorsPane(
                    dockPad = DockPadSettingsUiState(installedApps = apps, autoCloseAppNames = added),
                    busy = false,
                    onAddApp = { added = added + it },
                    onToggleApp = { _, _ -> },
                    onRemoveApp = { added = added - it },
                )
            }
        }
        compose.onNodeWithText("Add").performClick()

        compose.onNodeWithContentDescription("Add PPSSPP").assertExists()
        compose.onNodeWithContentDescription("Add RetroArch").performClick()
        compose.onNodeWithContentDescription("Undo RetroArch").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aLongAppListDrawsOnlyWhatShowsAndTheDPadReachesItsEnd() {
        val apps = (1..60).map { AutoCloseApp("org.a.app$it", "App $it") }
        compose.setContent {
            DockDoctorTheme {
                EmulatorsPane(
                    dockPad = DockPadSettingsUiState(installedApps = apps),
                    busy = false,
                    onAddApp = {},
                    onToggleApp = { _, _ -> },
                    onRemoveApp = {},
                )
            }
        }
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithContentDescription("Add App 1").assertExists()
        compose.onNodeWithContentDescription("Add App 60").assertDoesNotExist()

        compose.onNodeWithContentDescription("Add App 1").requestFocus()
        repeat(59) { compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) } }

        compose.onNodeWithContentDescription("Add App 60").assertIsFocused()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag(TestIds.PICKER_DONE).assertIsFocused()
    }
}
