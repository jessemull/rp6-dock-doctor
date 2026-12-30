package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class GesturesPaneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun eachSwitchChangesItsOwnSetting() {
        val calls = mutableListOf<String>()
        compose.setContent {
            DockDoctorTheme {
                GesturesPane(
                    mirror =
                        MirrorUiState(
                            homeAsBack = false,
                            selectL1Back = true,
                            comboHoldKillApp = true,
                            virtualMouse = false,
                        ),
                    gestures =
                        GestureActions(
                            onHomeAsBack = { calls += "home $it" },
                            onSelectL1Back = { calls += "back $it" },
                            onComboKill = { calls += "exit $it" },
                            onVirtualMouse = { calls += "mouse $it" },
                        ),
                )
            }
        }

        listOf("Home As Back", "Select + L1 Back", "Select + R1 Exit", "Virtual Mouse").forEach {
            compose.onNodeWithText(it).performClick()
        }
        compose.waitForIdle()

        assertEquals(listOf("home true", "back false", "exit false", "mouse true"), calls)
    }
}
