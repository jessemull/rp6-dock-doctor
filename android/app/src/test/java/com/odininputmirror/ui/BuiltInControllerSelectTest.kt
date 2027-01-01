package com.odininputmirror.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BuiltInControllerSelectTest {
    @get:Rule
    val compose = createComposeRule()

    private val retroid = ControllerDevice("Retroid Pocket Controller", "/dev/input/event7", "2022:3001", 1)
    private val forwarded = ControllerDevice("8BitDo N30 Pro 2", "/dev/input/event10", "2022:3001", 2)
    private val picks = mutableListOf<ControllerDevice?>()

    private fun show(
        choices: List<BuiltInChoice>,
        selectedGuid: String? = null,
        padLabels: Map<String, String> = emptyMap(),
    ) = compose.setContent {
        DockDoctorTheme {
            BuiltInControllerSelect(choices, selectedGuid, enabled = true, padLabels = padLabels, onSelect = {
                picks +=
                    it
            })
        }
    }

    @Test
    fun aControllerInUseIsListedButCannotBeChosen() {
        show(listOf(BuiltInChoice(retroid), BuiltInChoice(forwarded, inUse = true)))
        compose.onNodeWithText("Automatic", substring = true).performClick()

        val inUse = compose.onNode(hasText("In use") and hasClickAction())
        inUse.assertIsNotEnabled()
        inUse.performTouchInput { click() }
        compose.runOnIdle { assertEquals(emptyList<ControllerDevice?>(), picks) }

        compose.onNodeWithText(retroid.name).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf<ControllerDevice?>(retroid), picks) }
    }

    @Test
    fun aControllerGoesByTheNameTheUserGaveIt() {
        val named = forwarded.copy(stableId = "uniq/aa")
        show(listOf(BuiltInChoice(retroid), BuiltInChoice(named)), padLabels = mapOf("uniq/aa" to "Blue Pad"))
        compose.onNodeWithText("Automatic", substring = true).performClick()

        compose.onNodeWithText("Blue Pad").assertExists()
        compose.onNodeWithText(forwarded.name).assertDoesNotExist()
    }

    // The firmware's copy of a forwarded pad carries the built-in pad's guid.
    @Test
    fun aPickSavedByGuidNeverShowsAControllerInUse() {
        show(listOf(BuiltInChoice(forwarded, inUse = true), BuiltInChoice(retroid)), selectedGuid = "2022:3001")

        compose.onNodeWithText(retroid.name).assertExists()
        compose.onNodeWithText(forwarded.name).assertDoesNotExist()
    }
}
