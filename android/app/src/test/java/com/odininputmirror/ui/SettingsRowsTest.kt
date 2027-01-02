package com.odininputmirror.ui

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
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
import org.robolectric.Shadows.shadowOf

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
                    NumberValueRow(
                        "On connect",
                        "Delay",
                        value = 300,
                        disabled = false,
                        onChange = { saved += it },
                        tag = "row",
                    )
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
        compose.onNode(hasContentDescription("On connect") and hasStateDescription("300")).assertHasClickAction()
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
                    tag = "row",
                    limits = NumberLimits(max = 5_000),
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
                    tag = "row",
                    limits = NumberLimits(max = 5_000),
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

    private fun showForController(value: Long = 300) {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                if (shown) {
                    NumberValueRow(
                        "On connect",
                        "Delay",
                        value = value,
                        disabled = greyed,
                        onChange = { saved += it },
                        tag = "row",
                        limits = NumberLimits(max = 5_000),
                    )
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
    }

    private fun part(tag: String) = compose.onNodeWithTag(tag).apply { requestFocus() }

    private fun SemanticsNodeInteraction.press(key: Key) = performKeyInput { pressKey(key) }

    private fun assertShown(number: String) = compose.runOnIdle { assertEquals(number, field()!!.text.toString()) }

    @Test
    fun minusAndPlusChangeTheNumberAndARunOfPressesIsSavedOnce() {
        showForController()
        part(TestIds.part("row", TestIds.RAISE)).press(Key.DirectionCenter)
        part(TestIds.part("row", TestIds.RAISE)).press(Key.DirectionCenter)
        part(TestIds.part("row", TestIds.LOWER)).press(Key.DirectionCenter)
        assertShown("350")
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle { assertEquals(listOf(350L), saved) }
    }

    @Test
    fun theDpadStopsAtMinusTheNumberAndPlus() {
        showForController()
        part(TestIds.part("row", TestIds.LOWER)).press(Key.DirectionRight)
        compose.onNodeWithTag(TestIds.part("row", TestIds.FIELD)).assertIsFocused().press(Key.DirectionRight)
        compose.onNodeWithTag(TestIds.part("row", TestIds.RAISE)).assertIsFocused()
        assertShown("300")
    }

    @Test
    fun aOnTheNumberOpensItForTheKeyboard() {
        showForController()
        part(TestIds.part("row", TestIds.FIELD)).press(Key.DirectionCenter)
        compose.runOnIdle { assertTrue(field()!!.isFocused) }
    }

    @Test
    fun aHeldButtonKeepsGoingInLargerStepsAndLettingGoAddsNone() {
        showForController(value = 1_000)
        val raise = part(TestIds.part("row", TestIds.RAISE))
        raise.performKeyInput {
            keyDown(Key.DirectionCenter)
            // Five small steps, then two large ones.
            advanceEventTime(1_050)
            keyUp(Key.DirectionCenter)
        }
        assertShown("1750")
        // The next press is an ordinary one.
        raise.press(Key.DirectionCenter)
        assertShown("1800")
    }

    @Test
    fun aNumberStaysWithinItsLimits() {
        showForController(value = 4_980)
        part(TestIds.part("row", TestIds.RAISE)).press(Key.DirectionCenter)
        assertShown("5000")
        compose.onNodeWithTag(TestIds.part("row", TestIds.RAISE)).assertIsNotEnabled().assertIsFocused()
    }

    @Test
    fun aSteppedNumberIsSavedWhenTheRowGoes() {
        showForController()
        compose.mainClock.autoAdvance = false
        part(TestIds.part("row", TestIds.RAISE)).press(Key.DirectionCenter)
        shown = false
        compose.mainClock.advanceTimeBy(100)
        assertEquals(listOf(350L), saved)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun aDisabledNumberCannotBeChangedWithAController() {
        greyed = true
        showForController()
        for (tag in listOf(
            TestIds.part("row", TestIds.LOWER),
            TestIds.part("row", TestIds.FIELD),
            TestIds.part("row", TestIds.RAISE),
        )) {
            part(tag).assertIsNotEnabled().press(Key.DirectionCenter)
        }
        assertShown("300")
        compose.runOnIdle {
            assertFalse(field()!!.isFocused)
            assertEquals(emptyList<Long>(), saved)
        }
    }

    @Test
    fun aButtonAtWorkKeepsTheDpadAndTakesNoPress() {
        lateinit var inputMode: InputModeManager
        var working by mutableStateOf(false)
        var presses = 0
        compose.setContent {
            inputMode = LocalInputModeManager.current
            RowAction("Restore", onClick = { presses++ }, enabled = !working, loading = working)
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        val button = compose.onNodeWithText("Restore").apply { requestFocus() }
        working = true
        button.assertIsFocused().assertIsNotEnabled().press(Key.DirectionCenter)
        working = false
        button.assertIsFocused().press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(1, presses) }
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

    @Test
    fun theDpadScrollsTheWholeRowIntoViewNotOnlyItsButton() {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            PaneColumn(Modifier.height(200.dp)) {
                Spacer(Modifier.height(400.dp))
                ActionRow("Title", "Two lines\nof text\nor three") { RowAction("Open", onClick = {}) }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("Open").requestFocus().assertIsFocused()
        compose.waitForIdle()

        val description = compose.onNodeWithText("Two lines", substring = true).fetchSemanticsNode()
        assertEquals(description.size.height.toFloat(), description.boundsInRoot.height, 0.5f)
    }

    private var stored by mutableStateOf(300L)
    private var failures by mutableStateOf(0)

    private fun showStored(min: Long = 0) {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                NumberValueRow(
                    "On connect",
                    "Delay",
                    value = stored,
                    disabled = greyed,
                    onChange = { saved += it },
                    tag = "row",
                    saveFailures = failures,
                    limits = NumberLimits(min, max = 5_000),
                )
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
    }

    // Without waiting for the next frame, which a real press does not either.
    private fun click(tag: String) {
        val node = compose.onNodeWithTag(TestIds.part("row", tag)).fetchSemanticsNode()
        compose.runOnUiThread { node.config[SemanticsActions.OnClick].action!!() }
    }

    private fun runFrames(ms: Int) =
        repeat(ms / 100) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeBy(100)
        }

    @Test
    fun aPressInTheFrameAfterASaveIsSavedToo() {
        showStored()
        compose.mainClock.autoAdvance = false
        click(TestIds.RAISE)
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        var ms = 0
        while (saved.isEmpty() && ms++ < 2_000) compose.mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
        assertEquals(listOf(350L), saved)
        click(TestIds.RAISE)
        runFrames(1_000)
        assertEquals(listOf(350L, 400L), saved)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun goingBackToTheOldNumberDuringASlowSaveIsSavedAndStays() {
        showStored()
        click(TestIds.RAISE)
        runFrames(1_000)
        compose.runOnIdle { assertEquals(listOf(350L), saved) }
        click(TestIds.LOWER)
        runFrames(1_000)
        compose.runOnIdle { assertEquals(listOf(350L, 300L), saved) }
        compose.runOnIdle { stored = 350 }
        assertShown("300")
        compose.runOnIdle { stored = 300 }
        assertShown("300")
        // Set elsewhere, as by Restore Backup.
        compose.runOnIdle { stored = 900 }
        assertShown("900")
    }

    @Test
    fun aNumberThatCouldNotBeSavedGoesBack() {
        showStored()
        click(TestIds.RAISE)
        runFrames(1_000)
        assertShown("350")
        compose.runOnIdle { failures++ }
        assertShown("300")
    }

    @Test
    fun aHeldButtonStopsAtTheLowestNumber() {
        showStored(min = 100)
        part(TestIds.part("row", TestIds.LOWER)).performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(3_000)
            keyUp(Key.DirectionCenter)
        }
        assertShown("100")
        compose.onNodeWithTag(TestIds.part("row", TestIds.LOWER)).assertIsNotEnabled().assertIsFocused()
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle { assertEquals(listOf(100L), saved) }
    }

    @Test
    fun aNumberSteppedJustBeforeTheRowIsGreyedIsStillSaved() {
        showStored()
        click(TestIds.RAISE)
        compose.runOnIdle { greyed = true }
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle { assertEquals(listOf(350L), saved) }
    }

    @Test
    fun backUpAndDownLeaveTheKeyboardAndStayOnTheNumber() {
        showStored()
        val leaving =
            listOf<(EditText) -> Unit>(
                { it.onKeyPreIme(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)) },
                { it.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)) },
                {
                    it.onKeyDown(
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
                    )
                },
            )
        for (leave in leaving) {
            part(TestIds.part("row", TestIds.FIELD)).press(Key.DirectionCenter)
            compose.runOnIdle { assertTrue(field()!!.isFocused) }
            compose.runOnIdle { leave(field()!!) }
            compose.runOnIdle { assertFalse(field()!!.isFocused) }
            compose.onNodeWithTag(TestIds.part("row", TestIds.FIELD)).assertIsFocused()
        }
    }

    @Test
    fun aScreenReaderHearsTheNewNumberOnTheButtonPressed() {
        showStored()
        click(TestIds.RAISE)
        compose.onNodeWithTag(TestIds.part("row", TestIds.RAISE)).assert(hasStateDescription("350"))
    }
}
