package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
}
