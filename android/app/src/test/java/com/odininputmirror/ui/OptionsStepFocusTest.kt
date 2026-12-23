package com.odininputmirror.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The setup wizard's Options step walks its rows in order with the D-pad. The pad picks a next control
 * by screen distance, which skipped the full-width toggle row between two right-aligned buttons.
 * Laid out as the wizard lays it out: a scrolling column with the buttons pinned under it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
@OptIn(ExperimentalTestApi::class)
class OptionsStepFocusTest {
    @get:Rule
    val compose = createComposeRule()

    private val lastRow = FocusRequester()
    private val primary = FocusRequester()

    @Before
    fun show() {
        compose.setContent {
            DockDoctorTheme {
                Column(Modifier.fillMaxSize().padding(start = 24.dp, top = 15.dp, end = 24.dp, bottom = 16.dp)) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        OptionsStep(
                            notifState = null,
                            onNotifications = {},
                            dockController = DockController.External,
                            busy = false,
                            onDockController = {},
                            lastRowFocus = lastRow,
                            belowFocus = primary,
                        )
                        Spacer(Modifier.height(20.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsButton("Cancel", MaterialTheme.colorScheme.surface, {})
                        Spacer(Modifier.weight(1f))
                        SettingsButton("Back", MaterialTheme.colorScheme.surface, {})
                        SettingsButton(
                            "Next",
                            MaterialTheme.colorScheme.primaryContainer,
                            {},
                            Modifier.focusRequester(primary),
                        )
                    }
                }
            }
        }
    }

    private val notification get() = compose.onNodeWithText("Turn On")
    private val toggle get() = compose.onNodeWithText("Use Retroid's Controls When Docked")
    private val tile get() = compose.onNodeWithText("Add")
    private val next get() = compose.onNodeWithText("Next")

    private fun SemanticsNodeInteraction.press(key: Key) = performKeyInput { pressKey(key) }

    @Test
    fun downFromTheNotificationButtonReachesTheToggle() {
        notification.requestFocus()
        notification.press(Key.DirectionDown)
        toggle.assertIsFocused()
    }

    @Test
    fun downFromTheToggleReachesTheTileButtonAndUpComesBack() {
        toggle.requestFocus()
        toggle.press(Key.DirectionDown)
        tile.assertIsFocused()
        tile.press(Key.DirectionUp)
        toggle.assertIsFocused()
    }

    @Test
    fun upFromTheToggleReachesTheNotificationButton() {
        toggle.requestFocus()
        toggle.press(Key.DirectionUp)
        notification.assertIsFocused()
    }

    @Test
    fun downFromTheLastRowReachesTheNextButton() {
        tile.requestFocus()
        tile.press(Key.DirectionDown)
        next.assertIsFocused()
    }
}
