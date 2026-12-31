package com.odininputmirror.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ControllerMenuSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    @Test
    fun menuOptionsSayWhichIsSelectedAndWhetherThePadIsThere() {
        compose.setContent {
            DockDoctorTheme {
                androidx.compose.foundation.layout.Column {
                    ControllerMenuItem(onClick = {}, selected = true) {
                        ControllerMenuLabel(name = "Here", selected = true, presence = Presence.Connected)
                    }
                    ControllerMenuItem(onClick = {}, selected = false) {
                        ControllerMenuLabel(name = "Gone", selected = false, presence = Presence.Away)
                    }
                }
            }
        }

        compose.onNodeWithText("Here").assertIsSelected().assert(role(Role.RadioButton))
        compose.onNodeWithText("Gone").assertIsNotSelected()
        compose.onNodeWithContentDescription("Connected").assertExists()
        compose.onNodeWithContentDescription("Not connected").assertExists()
    }

    @Test
    fun aSelectSaysItIsADropdown() {
        compose.setContent {
            DockDoctorTheme {
                SelectBox(
                    label = "Pad",
                    muted = false,
                    enabled = true,
                    interaction = remember { MutableInteractionSource() },
                    focusRequester = remember { FocusRequester() },
                    onClick = {},
                )
            }
        }

        compose.onNodeWithText("Pad").assert(role(Role.DropdownList)).assertIsEnabled()
    }

    @Test
    fun aSelectThatWillNotOpenSaysSo() {
        compose.setContent {
            DockDoctorTheme {
                SelectBox(
                    label = "Pad",
                    muted = true,
                    enabled = false,
                    interaction = remember { MutableInteractionSource() },
                    focusRequester = remember { FocusRequester() },
                    onClick = {},
                )
            }
        }

        compose.onNodeWithText("Pad").assertIsNotEnabled()
    }
}
