package com.odininputmirror.ui

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.odininputmirror.ui.profile.FocusAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shown by mutableStateOf(true)
    private var greyed by mutableStateOf(false)
    private val saved = mutableListOf<Long>()

    private fun showNumberRow() {
        compose.setContent {
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                if (shown) {
                    NumberValueRow("On connect", "Delay", value = 300, disabled = false, onChange = { saved += it })
                }
            }
        }
    }

    private fun field(view: View = compose.activity.window.decorView): EditText? =
        view as? EditText
            ?: (view as? ViewGroup)?.let { group ->
                (0 until group.childCount).firstNotNullOfOrNull { field(group.getChildAt(it)) }
            }

    @Test
    fun theIdleNumberFieldCannotTakeFocus() {
        showNumberRow()
        compose.runOnIdle {
            assertFalse(field()!!.isFocusable)
            assertFalse(field()!!.isFocusableInTouchMode)
        }
    }

    @Test
    fun aScreenReaderHearsTheNumber() {
        showNumberRow()
        compose.onNode(hasText("On connect") and hasStateDescription("300")).assertHasClickAction()
    }

    @Test
    fun aNumberTypedButNotConfirmedIsSavedWhenTheRowGoes() {
        showNumberRow()
        compose.runOnIdle {
            val edit = field()!!
            edit.isFocusableInTouchMode = true
            assertTrue(edit.requestFocus())
            edit.setText("450")
        }
        compose.runOnIdle { shown = false }
        compose.runOnIdle { assertEquals(listOf(450L), saved) }
    }

    @Test
    fun aNumberOverTheLimitIsSavedAndShownAsTheLimit() {
        compose.setContent {
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                NumberValueRow(
                    "On connect",
                    "Delay",
                    value = 300,
                    disabled = false,
                    onChange = { saved += it },
                    max = 5_000,
                )
            }
        }
        typeAndConfirm("9999")
        compose.runOnIdle {
            assertEquals(listOf(5_000L), saved)
            assertEquals("5000", field()!!.text.toString())
        }
    }

    // Nothing changes in the settings then, so the row itself has to put the limit back.
    @Test
    fun aNumberOverTheLimitAlreadyStoredStillShowsTheLimit() {
        compose.setContent {
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                NumberValueRow(
                    "On connect",
                    "Delay",
                    value = 5_000,
                    disabled = false,
                    onChange = { saved += it },
                    max = 5_000,
                )
            }
        }
        typeAndConfirm("9999")
        compose.runOnIdle {
            assertEquals(emptyList<Long>(), saved)
            assertEquals("5000", field()!!.text.toString())
        }
    }

    private fun typeAndConfirm(number: String) {
        compose.runOnIdle {
            val edit = field()!!
            edit.isFocusableInTouchMode = true
            assertTrue(edit.requestFocus())
            edit.setText(number)
        }
        compose.runOnIdle { field()!!.onEditorAction(EditorInfo.IME_ACTION_DONE) }
    }

    private fun focusNumberRow(
        disabled: Boolean = false,
        value: Long = 300,
    ): SemanticsNodeInteraction {
        greyed = disabled
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                Column {
                    if (shown) {
                        NumberValueRow(
                            "On connect",
                            "Delay",
                            value = value,
                            disabled = greyed,
                            onChange = { saved += it },
                            modifier = Modifier.testTag("row"),
                            max = 5_000,
                        )
                    }
                    Box(Modifier.testTag("other").size(10.dp).focusable())
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        return compose.onNodeWithTag("row").apply { requestFocus() }
    }

    private fun SemanticsNodeInteraction.press(
        first: Key,
        second: Key? = null,
        third: Key? = null,
        fourth: Key? = null,
    ) = performKeyInput { listOfNotNull(first, second, third, fourth).forEach { pressKey(it) } }

    private fun assertShown(number: String) = compose.runOnIdle { assertEquals(number, field()!!.text.toString()) }

    @Test
    fun aControllerChangesAndSavesANumberWithoutTheKeyboard() {
        val row = focusNumberRow()
        row.press(Key.DirectionCenter)
        compose.onNodeWithText("A Save", substring = true).assertExists()
        row.press(Key.DirectionRight)
        assertShown("350")
        row.press(Key.DirectionLeft)
        row.press(Key.DirectionLeft)
        assertShown("250")
        compose.runOnIdle {
            assertEquals(emptyList<Long>(), saved)
            assertFalse(field()!!.isFocused)
        }

        row.press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(listOf(250L), saved) }
        compose.onNodeWithText("A Save", substring = true).assertDoesNotExist()
    }

    @Test
    fun backPutsTheOldNumberBack() {
        val row = focusNumberRow()
        row.press(Key.DirectionCenter, Key.DirectionRight, Key.Back)
        assertShown("300")
        // The row is itself again: the D-pad no longer changes the number.
        row.press(Key.DirectionRight)
        assertShown("300")
        compose.runOnIdle { assertEquals(emptyList<Long>(), saved) }
    }

    @Test
    fun aNumberBeingChangedStaysWithinItsLimits() {
        val row = focusNumberRow(value = 4_980)
        row.press(Key.DirectionCenter, Key.DirectionRight)
        assertShown("5000")
        repeat(40) { row.press(Key.DirectionLeft) }
        assertShown("0")
    }

    @Test
    fun upAndDownDoNotLeaveANumberBeingChanged() {
        val row = focusNumberRow()
        row.press(Key.DirectionCenter, Key.DirectionRight, Key.DirectionDown, Key.DirectionUp)
        row.assertIsFocused()
        compose.runOnIdle { assertEquals(emptyList<Long>(), saved) }
    }

    @Test
    fun aNumberBeingChangedIsSavedWhenFocusMovesOn() {
        val row = focusNumberRow()
        row.press(Key.DirectionCenter, Key.DirectionRight)
        compose.onNodeWithTag("other").requestFocus()
        compose.runOnIdle { assertEquals(listOf(350L), saved) }
    }

    @Test
    fun aNumberBeingChangedIsSavedWhenTheRowGoes() {
        focusNumberRow().press(Key.DirectionCenter, Key.DirectionRight)
        compose.runOnIdle { shown = false }
        compose.runOnIdle { assertEquals(listOf(350L), saved) }
    }

    @Test
    fun aDisabledNumberCannotBeChangedWithAController() {
        val row = focusNumberRow(disabled = true)
        row.press(Key.DirectionCenter, Key.DirectionRight)
        assertShown("300")
        row.assertIsNotEnabled()
    }

    @Test
    fun aNumberGreyedWhileBeingChangedGoesBackToTheOldOne() {
        val row = focusNumberRow()
        row.press(Key.DirectionCenter, Key.DirectionRight)
        compose.runOnIdle { greyed = true }
        assertShown("300")
        compose.onNodeWithText("A Save", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Long>(), saved) }
    }

    @Test
    fun aHelpTopicReportsItsFocus() {
        var reported = 0
        lateinit var inputMode: InputModeManager
        lateinit var row: FocusRequester
        compose.setContent {
            inputMode = LocalInputModeManager.current
            val anchor = remember { FocusAnchor() }
            row = anchor.requester
            HelpTopicRow("Topic", anchor = anchor, onFocused = { reported++ }, onClick = {})
        }
        compose.runOnIdle {
            inputMode.requestInputMode(InputMode.Keyboard)
            row.requestFocus()
        }
        compose.runOnIdle { assertEquals(1, reported) }
    }
}
