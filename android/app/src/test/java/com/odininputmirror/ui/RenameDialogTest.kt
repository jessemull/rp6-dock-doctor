package com.odininputmirror.ui

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.odininputmirror.data.PadNames
import com.odininputmirror.ui.profile.RETROID_POCKET_6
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class RenameDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()

    private fun show(name: String = "Blue Xbox") {
        compose.setContent {
            DockDoctorTheme {
                RenameDialog(
                    RenameTarget("uniq/aa", name, "Xbox Wireless Controller"),
                    onRename = { calls += "name:$it" },
                    onDismiss = { calls += "closed" },
                )
            }
        }
        compose.waitForIdle()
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
}
