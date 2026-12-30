package com.odininputmirror.ui

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
