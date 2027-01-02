package com.odininputmirror.ui

import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.test.platform.app.InstrumentationRegistry
import com.odininputmirror.data.PadNames
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import android.view.KeyEvent as AndroidKeyEvent

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class RenameDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()

    private val bridge = GamepadBridge()

    private fun show(name: String = "Blue Xbox") {
        // A controller is in use, not the touchscreen: buttons only take the focus then.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent { Box(name) }
        compose.waitForIdle()
    }

    @Composable
    private fun Box(name: String) {
        DockDoctorTheme {
            CompositionLocalProvider(LocalGamepadBridge provides bridge) {
                RenameDialog(
                    RenameTarget("uniq/aa", name, "Xbox Wireless Controller"),
                    onRename = { calls += "name:$it" },
                    onDismiss = { calls += "closed" },
                )
            }
        }
    }

    private fun find(view: View): EditText? =
        when (view) {
            is EditText -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }

    private fun field() = find(ShadowDialog.getLatestDialog().window!!.decorView)!!

    private fun click(id: String) = compose.onNodeWithTag(id).performClick()

    @Test
    fun theFieldStartsWithTheNameShownAndSavesWhatIsTyped() {
        show()
        assertEquals("Blue Xbox", field().text.toString())
        assertEquals("Xbox Wireless Controller", field().hint.toString())

        compose.runOnUiThread { field().setText("Couch Pad") }
        click(TestIds.DIALOG_CONFIRM)

        assertEquals(listOf("name:Couch Pad", "closed"), calls)
    }

    @Test
    fun savingAnUntouchedNameOnlyCloses() {
        show()
        click(TestIds.DIALOG_CONFIRM)

        assertEquals(listOf("closed"), calls)
    }

    @Test
    fun theFocusStartsOnCancel() {
        show()
        compose.mainClock.advanceTimeBy(1_000)

        compose.onNodeWithTag(TestIds.DIALOG_CANCEL).assertIsFocused()
    }

    @Test
    fun aTypedNameOutlivesARestartOfTheScreen() {
        val restarts = StateRestorationTester(compose)
        restarts.setContent { Box("Blue Xbox") }
        compose.waitForIdle()
        compose.runOnUiThread { field().setText("Couch Pad") }

        restarts.emulateSavedInstanceStateRestore()
        assertEquals("Couch Pad", field().text.toString())
        click(TestIds.DIALOG_CONFIRM)

        assertEquals(listOf("name:Couch Pad", "closed"), calls)
    }

    @Test
    fun theBoxIsTheWindowForInjectedKeysAndDropsAPadsOwnWhileTheRawStreamNavigates() {
        show()
        assertEquals(ShadowDialog.getLatestDialog().window!!.decorView, bridge.topWindow)

        val press =
            AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_BUTTON_A, 0, 0, 0, 0, 0, PAD)
        try {
            RawNavGate.shared.live = true
            assertTrue(compose.onNodeWithTag(TestIds.DIALOG_CANCEL).performKeyPress(KeyEvent(press)))
            assertEquals("the press reached Cancel", emptyList<String>(), calls)
        } finally {
            RawNavGate.shared.live = false
        }
    }

    @Test
    fun cancelChangesNothing() {
        show()
        compose.runOnUiThread { field().setText("Couch Pad") }
        click(TestIds.DIALOG_CANCEL)

        assertEquals(listOf("closed"), calls)
    }

    @Test
    fun theOriginalNameCanBeTakenBackOnlyWhenAnotherIsInUse() {
        show()
        compose.onNodeWithTag(TestIds.DIALOG_ORIGINAL_NAME).assertIsEnabled()
        click(TestIds.DIALOG_ORIGINAL_NAME)

        assertEquals(listOf("name:", "closed"), calls)
    }

    @Test
    fun aControllerWithItsOwnNameHasNothingToGoBackTo() {
        show(name = "Xbox Wireless Controller")

        compose.onNodeWithTag(TestIds.DIALOG_ORIGINAL_NAME).assertIsNotEnabled()
    }

    @Test
    fun aTouchOpensTheFieldAndDoneOnTheKeyboardSaves() {
        show()
        assertFalse("the D-pad must pass over it", field().isFocusable)

        compose.runOnUiThread {
            field().performClick()
            assertTrue(field().isFocused)
            field().append("x".repeat(PadNames.MAX_LENGTH))
            field().onEditorAction(EditorInfo.IME_ACTION_DONE)
        }
        compose.waitForIdle()

        assertEquals(listOf("name:" + ("Blue Xbox" + "x".repeat(30)).take(PadNames.MAX_LENGTH), "closed"), calls)
    }

    private companion object {
        const val PAD = InputDevice.SOURCE_GAMEPAD
    }
}
