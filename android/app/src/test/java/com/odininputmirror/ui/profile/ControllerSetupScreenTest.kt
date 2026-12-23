package com.odininputmirror.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.github.takahirom.roborazzi.captureRoboImage
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The controller setup screen: walking the tiles, changing one, Map All, and presets. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class ControllerSetupScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var wizard by mutableStateOf(WizardUiState())
    private var remap by mutableStateOf(SetupFixtures.remap())
    private val calls = mutableListOf<String>()

    private val actions =
        ControllerSetupActions(
            onMapAll = { calls += "mapAll" },
            onCancelMapping = { calls += "cancelMapping" },
            onPickRow = { calls += "pickRow:$it" },
            onPick = { calls += "pick:${it.role}" },
            onCancelPick = { calls += "cancelPick" },
            onClearRemap = { calls += "clear:$it" },
            onPreset = { calls += "preset:${it.map}" },
            onResetToDefault = { calls += "factory" },
            onClose = { calls += "close" },
            onMapOne = { calls += "mapOne:$it" },
            onLayout = { calls += "layout:$it" },
        )

    private fun show() {
        compose.setContent {
            DockDoctorTheme {
                ControllerSetupScreen(SetupFixtures.test(), wizard, remap, null, actions)
            }
        }
        // Past the focus anchor's retries, so they cannot pull focus back mid-test.
        compose.mainClock.advanceTimeBy(2_000)
    }

    private fun set(change: () -> Unit) {
        change()
        Snapshot.sendApplyNotifications()
        compose.waitForIdle()
    }

    private fun tile(icon: SlotIcon) = compose.onNodeWithTag(calloutTileTag(icon))

    private fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }

    @Test
    fun theDpadWalksAColumnAndCrossesToTheOther() {
        show()
        tile(SlotIcon.LEFT_TRIGGER).requestFocus()
        press(Key.DirectionDown)
        tile(SlotIcon.LEFT_BUMPER).assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        tile(SlotIcon.DPAD_UP).assertIsFocused()
        press(Key.DirectionRight)
        tile(SlotIcon.Y).assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        tile(SlotIcon.A).assertIsFocused()
        press(Key.DirectionLeft)
        tile(SlotIcon.DPAD_DOWN).assertIsFocused()
    }

    @Test
    fun aOpensATileAndYResetsIt() {
        show()
        tile(SlotIcon.A).performClick()
        tile(SlotIcon.A).requestFocus()
        press(Key.ButtonY)
        assertEquals(listOf("pickRow:A", "clear:A"), calls)
    }

    @Test
    fun theLayoutToggleAsksForTheOtherDrawing() {
        show()
        compose.onNodeWithText("D-Pad on Top").performClick()
        compose.onNodeWithText("Stick on Top").performClick()
        assertEquals(listOf("layout:SYMMETRIC", "layout:OFFSET"), calls)
    }

    @Test
    fun aRemappedTileSaysWhatItActsAs() {
        show()
        compose.onNodeWithText("Acts as B button").assertExists()
        compose.onNodeWithText("B button").assertExists()
    }

    @Test
    fun theChangeSheetPicksOrMapsByPressing() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        compose.onNodeWithText("A button acts as").assertExists()
        compose.onNodeWithText("Now: B button").assertExists()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).performClick()
        compose.onNodeWithTag(MAP_BY_PRESSING_TAG).performClick()
        assertEquals(listOf("pick:X", "cancelPick", "mapOne:A"), calls)
    }

    @Test
    fun mapAllShowsTheStepAndProgressThenLetGo() {
        wizard = SetupFixtures.mapping(index = 5)
        show()
        compose.onNodeWithText("Press Right bumper on the controller").assertExists()
        compose.onNodeWithText("6 of 20").assertExists()
        compose.onNodeWithText("Back on the Retroid cancels.").assertExists()
        set { wizard = SetupFixtures.mapping(index = 5, settling = true) }
        compose.onNodeWithText("Got it. Let go…").assertExists()
    }

    @Test
    fun aStickStepAsksForTheStickDirection() {
        wizard = SetupFixtures.mapping(index = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.LEFTX })
        show()
        compose.onNodeWithText("Push the left stick right").assertExists()
    }

    @Test
    fun aFinishedMapAllSaysWhatWasSetUntilDone() {
        val steps = SetupFixtures.steps.size
        wizard = SetupFixtures.mapping(index = 5).copy(saved = true)
        show()
        set { wizard = WizardUiState() }
        compose.onNodeWithText("Saved").assertExists()
        compose.onNodeWithText("Set: 5. Skipped: ${steps - 5}. Skipped ones keep their old setting.").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_saved.png")
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("8BitDo N30 Pro 2").assertExists()
        compose.onNodeWithText("Saved").assertDoesNotExist()
    }

    @Test
    fun presetsPreviewWithoutSavingAndApplyOnA() {
        remap = SetupFixtures.remap(remaps = Remaps())
        show()
        compose.onNodeWithText("Presets").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(presetTag(4)).assertIsFocused()
        compose.mainClock.advanceTimeBy(2_000)
        press(Key.DirectionLeft)
        compose.onNodeWithTag(presetTag(3)).assertIsFocused()
        press(Key.DirectionLeft)
        compose.onNodeWithTag(presetTag(2)).assertIsFocused()
        press(Key.DirectionLeft)
        compose.onNodeWithTag(presetTag(1)).assertIsFocused()
        compose.onNodeWithText("Acts as B button").assertExists()
        compose.onNodeWithText("Acts as A button").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_presets.png")
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(presetTag(1)).performClick()
        assertEquals(listOf("preset:${Remaps.swapFaceButtons().map}"), calls)
        compose.onNodeWithText("Acts as B button").assertDoesNotExist()
    }

    @Test
    fun factoryDefaultAsksForASecondPress() {
        show()
        compose.onNodeWithText("Presets").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(presetTag(3)).performClick()
        compose.onNodeWithText("Press A again to forget Map All and every change.").assertExists()
        assertNull(calls.firstOrNull())
        compose.onNodeWithTag(presetTag(3)).performClick()
        assertEquals(listOf("factory"), calls)
    }
}
