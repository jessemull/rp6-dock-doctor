package com.odininputmirror.ui.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The controller setup screen: walking the tiles, changing one, Press to Map, and presets. */
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class ControllerSetupScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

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
            onPickPart = { calls += "pickPart:${it.role}:${it.direction}" },
            session =
                SessionActions(
                    onLayout = { calls += "layout:$it" },
                    onTesting = { calls += if (it) "test" else "endTest" },
                ),
            mapping =
                MappingActions(
                    onPause = { calls += "pause" },
                    onResume = { calls += "resume" },
                    onSkip = { calls += "skip" },
                    onBack = { calls += "back" },
                    onRedo = { calls += "redo:$it" },
                    onDone = { calls += "done" },
                    onKeepGoing = { calls += "keepGoing" },
                    onSave = { calls += "save" },
                ),
        )

    private var testState by mutableStateOf(SetupFixtures.test())

    private fun show(
        test: TestUiState = SetupFixtures.test(),
        undocked: Boolean = false,
    ) {
        testState = test
        compose.setContent {
            DockDoctorTheme {
                ControllerSetupScreen(testState, wizard, remap, null, actions, undocked = undocked)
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

    private fun press(key: Key) = compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }

    @Test
    fun theDpadWalksAColumnAndCrossesToTheOther() {
        show()
        // The Xbox drawing: Select and Start stand above it, the columns run top to bottom by where each
        // part sits, and across lands on the tile nearest in height.
        tile(SlotIcon.LEFT_TRIGGER).requestFocus()
        press(Key.DirectionUp)
        tile(SlotIcon.VIEW).assertIsFocused()
        press(Key.DirectionRight)
        tile(SlotIcon.MENU).assertIsFocused()
        press(Key.DirectionDown)
        tile(SlotIcon.RIGHT_TRIGGER).assertIsFocused()
        press(Key.DirectionLeft)
        tile(SlotIcon.LEFT_TRIGGER).assertIsFocused()
        press(Key.DirectionDown)
        tile(SlotIcon.LEFT_BUMPER).assertIsFocused()
        press(Key.DirectionDown)
        tile(SlotIcon.LEFT_STICK_CLICK).assertIsFocused()
        press(Key.DirectionDown)
        tile(SlotIcon.DPAD_UP).assertIsFocused()
    }

    @Test
    fun undockedTheListeningStepKeepsItsButtonsAndTilesReachable() {
        wizard = SetupFixtures.mapping()
        show(undocked = true)
        compose.onNodeWithText("Previous").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Done").performClick()
        tile(SlotIcon.A).performClick()
        assertEquals(listOf("back", "skip", "done", "redo:A"), calls)
    }

    @Test
    fun mappingSaysHowToHoldForTheOtherWays() {
        wizard = SetupFixtures.mapping()
        show()
        compose
            .onNodeWithText(
                "Press and hold L1 for the previous button, R1 for the next button and A to navigate the screen.",
            ).assertExists()
        compose.onNodeWithText("Mapping").assertDoesNotExist()
    }

    @Test
    fun aRefusedPressReplacesTheLineUnderTheTitle() {
        wizard = SetupFixtures.mapping().let { it.copy(wizard = it.wizard.copy(notice = "A is already assigned.")) }
        show()
        compose.onNodeWithText("A is already assigned.").assertExists()
        compose.onNodeWithText("Press and hold L1", substring = true).assertDoesNotExist()
    }

    @Test
    fun backSwitchesBetweenMappingAndNavigatingAndKeepsGoingFromTheQuestion() {
        wizard = SetupFixtures.mapping()
        show()
        val back = { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() } }
        back()
        set { wizard = SetupFixtures.mapping(paused = true) }
        back()
        set { wizard = SetupFixtures.mapping(confirming = true) }
        back()
        compose.waitForIdle()
        assertEquals(listOf("pause", "resume", "keepGoing"), calls)
    }

    @Test
    fun undockedBackEndsTheTest() {
        show(undocked = true)
        compose.onNodeWithText("Test").performClick()
        compose.onNodeWithText("Hold Select + Start to Exit").assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(listOf("test", "endTest"), calls)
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
    fun pressesLightOnlyWhileTestingAndHoldingBEndsIt() {
        show(SetupFixtures.test(lit = setOf(SlotIcon.A)))
        compose.onNodeWithText("Hold Select + Start to Exit").assertDoesNotExist()
        compose.onNodeWithText("Test").performClick()
        compose.onNodeWithText("Hold Select + Start to Exit").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_test.png")
        set { testState = testState.copy(exitRequested = true) }
        compose.onNodeWithText("Hold Select + Start to Exit").assertDoesNotExist()
        assertEquals(listOf("test", "endTest"), calls)
    }

    @Test
    fun doneEndsTesting() {
        show()
        compose.onNodeWithText("Test").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf("test", "endTest"), calls)
    }

    @Test
    fun theLayoutSelectAsksForTheChosenDrawing() {
        show()
        val layout = compose.onNodeWithTag(LAYOUT_FIELD_TAG)
        layout.assertTextContains("Offset Sticks")
        layout.performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/setup_layout.png")
        compose.onNodeWithTag("$LAYOUT_FIELD_TAG:1").performClick()
        compose.onNodeWithTag("$LAYOUT_FIELD_TAG:1").assertDoesNotExist()
        layout.performClick()
        compose.onNodeWithTag("$LAYOUT_FIELD_TAG:0").performClick()
        assertEquals(listOf("layout:SYMMETRIC", "layout:OFFSET"), calls)
    }

    @Test
    fun aRemappedTileShowsTheTargetName() {
        show()
        tile(SlotIcon.A).assertTextContains("B Button")
        tile(SlotIcon.B).assertTextContains("B Button")
    }

    @Test
    fun aStickTileListsTheStickPartsAndEachOpensItsChoices() {
        show()
        compose.onNodeWithTag(calloutTileTag(SlotIcon.LEFT_STICK_CLICK)).assertTextContains("Left Stick").performClick()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTSTICK))).assertTextContains("Press")
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).assertTextContains("Up").performClick()
        assertEquals(listOf("pickPart:LEFTY:-1"), calls)
    }

    @Test
    fun aRemappedStickDirectionShowsOnItsTileAndInItsList() {
        remap =
            SetupFixtures.remap(remaps = Remaps().with(RoleTarget(GamepadRole.RIGHTX, 1), RoleTarget(GamepadRole.A)))
        show()
        compose.onNodeWithTag(calloutTileTag(SlotIcon.RIGHT_STICK_CLICK)).performClick()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.RIGHTX, 1))).assertTextContains("A Button")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        captureScreenRoboImage("src/test/screenshots/setup_stick.png")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.RIGHTX, 1))).assertDoesNotExist()
        tile(SlotIcon.RIGHT_STICK_CLICK).assertIsFocused()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun afterAStickPartChoiceTheMenuOpensAgain() {
        show()
        tile(SlotIcon.LEFT_STICK_CLICK).performClick()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).performClick()
        set { remap = remap.copy(picking = RoleTarget(GamepadRole.LEFTY, -1)) }
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).assertDoesNotExist()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.A))).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        set { remap = remap.copy(picking = null) }
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.A))).assertDoesNotExist()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).assertDoesNotExist()
        tile(SlotIcon.LEFT_STICK_CLICK).assertIsFocused()
        assertEquals(listOf("pickPart:LEFTY:-1", "cancelPick"), calls)
    }

    @Test
    fun theChangeSheetSavesOnlyTheLastChoiceOnDone() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        // Each choice reads as its tile does on the drawing.
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.LEFTY, -1))).assertTextContains("Left Stick Up")
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.RIGHTSTICK))).assertTextContains("R3")
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).performClick()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.Y))).performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(DONE_CHOICE_TAG).performClick()
        assertEquals(listOf("pick:Y"), calls)
    }

    @Test
    fun cancelLeavesTheChangeSheetWithoutSaving() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancelPick"), calls)
    }

    @Test
    fun resetInTheSheetChoosesTheControlItselfAndDoneSavesIt() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        compose.onNodeWithText("Reset").performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(DONE_CHOICE_TAG).performClick()
        assertEquals(listOf("pick:A"), calls)
    }

    @Test
    fun pressToMapSaysItIsReadingUntilItIsReady() {
        wizard = WizardUiState(open = true, controllerName = "8BitDo N30 Pro 2", loading = true)
        show()
        compose.onNodeWithText("Reading the controller…").assertExists()
        compose.onNodeWithText("Next").assertIsNotEnabled()
    }

    @Test
    fun aHoldShowsTheHeldControlBesideItsBar() {
        wizard = SetupFixtures.mapping().copy(held = CaptureResult.Button(0x137), holdCycle = 0, holdCycleMs = 450)
        show()
        compose.onNodeWithText("R1").assertExists()
        set { wizard = SetupFixtures.mapping() }
        compose.onNodeWithText("R1").assertDoesNotExist()
    }

    @Test
    fun theControlsOwnCellPutsItBack() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.A))).performClick()
        compose.onNodeWithTag(DONE_CHOICE_TAG).performClick()
        assertEquals(listOf("pick:A"), calls)
    }

    @Test
    fun mapAllShowsTheStepAndProgressThenLetGo() {
        wizard = SetupFixtures.mapping(index = 5)
        show()
        compose.onNodeWithText("Press Right Bumper on the Controller").assertExists()
        compose.onNodeWithText("6 of 24").assertExists()
        // What was pressed for a control set this session stands where its mark was; the label stays short.
        tile(SlotIcon.LEFT_BUMPER).assertTextContains("Left Bumper").assertTextContains("L1")
        // Nothing set yet: a dash instead of the mark.
        tile(SlotIcon.VIEW).assertTextContains("—")
    }

    @Test
    fun navigatingOffersTheWaysOnAndATileRedoesItsControl() {
        wizard = SetupFixtures.mapping(index = 5, paused = true)
        show()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_map_paused.png")
        compose.onNodeWithText("Next Up: Right Bumper").assertExists()
        compose
            .onNodeWithText("Use the D-pad in navigation mode to make a selection. Press B to map more buttons.")
            .assertExists()
        compose.onNodeWithText("Next").assertIsFocused()
        compose.onNodeWithText("Previous").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Done").performClick()
        tile(SlotIcon.B).performClick()
        assertEquals(listOf("back", "skip", "done", "redo:B"), calls)
    }

    @Test
    fun theQuestionCountsTheChangesAndSavesOnlyOnSave() {
        wizard = SetupFixtures.mapping(index = 18, confirming = true)
        show()
        compose.onNodeWithText("Save these buttons?").assertExists()
        compose.onNodeWithText("18 changed, 6 unchanged.").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_map_review.png")
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("keepGoing", "cancelMapping", "save"), calls)
    }

    @Test
    fun afterTheLastStepKeepGoingLeavesATileToRedo() {
        wizard = SetupFixtures.mapping(index = SetupFixtures.steps.size, paused = true)
        show()
        compose.onNodeWithText("Choose a Button to Redo").assertExists()
        compose.onNodeWithText("Next").assertIsNotEnabled()
        tile(SlotIcon.A).performClick()
        assertEquals(listOf("redo:A"), calls)
    }

    @Test
    fun eachStickAsksForAllFourDirectionsThenItsClick() {
        val leftX = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.LEFTX }
        val titles =
            listOf(
                "Tilt the Left Stick Right",
                "Tilt the Left Stick Left",
                "Tilt the Left Stick Down",
                "Tilt the Left Stick Up",
                "Press Left Stick Press on the Controller",
            )
        wizard = SetupFixtures.mapping(index = leftX)
        show()
        titles.forEachIndexed { offset, title ->
            set { wizard = SetupFixtures.mapping(index = leftX + offset) }
            compose.onNodeWithText(title).assertExists()
        }
    }

    @Test
    fun aFinishedMapAllGoesStraightBackToTheController() {
        wizard = SetupFixtures.mapping(index = 5).copy(saved = true)
        show()
        set { wizard = WizardUiState() }
        compose.onNodeWithText("8BitDo N30 Pro 2").assertExists()
        compose.onNodeWithText("Press to Map").assertExists()
    }

    // Robolectric's popup window never takes focus, so preview-on-focus is checked on a device.
    @Test
    fun presetsApplyOnA() {
        remap = SetupFixtures.remap(remaps = Remaps())
        show()
        field().assertTextContains("Standard")
        field().performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        captureScreenRoboImage("src/test/screenshots/setup_presets.png")
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(presetTag(1)).performClick()
        assertEquals(listOf("preset:${Remaps.swapFaceButtons().map}"), calls)
        compose.onNodeWithTag(presetTag(0)).assertDoesNotExist()
    }

    @Test
    fun customRemapsShowAsCustomAndFactoryDefaultAppliesAtOnce() {
        show()
        field().assertTextContains("Custom")
        field().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(presetTag(4)).assertTextContains("Custom", substring = true)
        compose.onNodeWithTag(presetTag(3)).performClick()
        assertEquals(listOf("factory"), calls)
    }

    @Test
    fun backClosesThePresetListWithoutApplying() {
        show()
        field().performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(presetTag(0)).assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun withoutForwardingMapAllIsOffButRemapsStillWork() {
        show(SetupFixtures.test(blocker = MappingBlocker.TestNeedsForwarding))
        compose
            .onNodeWithText("Dock with this controller on to light up presses and use Press to Map.")
            .assertExists()
        compose.onNodeWithText("Press to Map").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_offline.png")
        tile(SlotIcon.A).performClick()
        field().performClick()
        assertEquals(listOf("pickRow:A"), calls)
        compose.onNodeWithTag(presetTag(0)).assertExists()
    }

    private fun field() = compose.onNodeWithTag(PRESET_FIELD_TAG)
}
