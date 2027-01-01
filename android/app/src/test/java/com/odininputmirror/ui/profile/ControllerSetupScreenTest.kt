package com.odininputmirror.ui.profile

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.remapChoices
import com.odininputmirror.ui.GamepadBridge
import com.odininputmirror.ui.LocalGamepadBridge
import com.odininputmirror.ui.RenameTarget
import com.odininputmirror.ui.SetupPadChoice
import com.odininputmirror.ui.TestIds
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val shown = mutableListOf<Boolean>()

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
                    onShown = { shown += it },
                    onRename = { target, name -> calls += "rename:${target.stableId}:$name" },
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
    private var disconnected by mutableStateOf(false)

    private fun show(
        test: TestUiState = SetupFixtures.test(),
        undocked: Boolean = false,
        pads: List<SetupPadChoice> = emptyList(),
        setupPlayer: Int = 1,
        onSelectPad: (Int) -> Unit = {},
        rearKeys: Boolean = false,
        layout: PadLayout = PadLayout.OFFSET,
    ) {
        testState = test
        compose.setContent {
            DockDoctorTheme {
                ControllerSetupScreen(
                    testState,
                    wizard,
                    remap,
                    actions,
                    undocked = undocked,
                    pads = pads,
                    setupPlayer = setupPlayer,
                    onSelectPad = onSelectPad,
                    disconnected = disconnected,
                    rearKeys = rearKeys,
                    layout = layout,
                )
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

    private fun look(icon: SlotIcon) = tile(icon).fetchSemanticsNode().config[TileLookKey]

    private fun press(key: Key) = compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }

    @Test
    fun aMappingCutOffByForwardingSaysHowToGoOn() {
        wizard = WizardUiState(open = true, controllerName = "Pad", paused = true, interrupted = true)
        show()

        compose.onNodeWithText("press B to go on", substring = true).assertExists()
    }

    @Test
    fun renameIsForTheControllerOnScreenAndOffWithoutOne() {
        val blue = RenameTarget("uniq/aa", "Blue Xbox", "Xbox Wireless Controller")
        show(
            pads = listOf(SetupPadChoice(1, "Couch Pad"), SetupPadChoice(2, "Blue Xbox", rename = blue)),
            setupPlayer = 2,
        )

        compose.onNodeWithTag(TestIds.SETUP_RENAME).performClick()
        compose.onNodeWithTag(TestIds.DIALOG_ORIGINAL_NAME).performClick()

        assertEquals(listOf("rename:uniq/aa:"), calls.filter { it.startsWith("rename") })
        compose.onNodeWithTag(TestIds.DIALOG_RENAME).assertDoesNotExist()
    }

    @Test
    fun renameIsDimmedWithNoControllerToName() {
        show(pads = listOf(SetupPadChoice(1, "Couch Pad")))

        compose.onNodeWithTag(TestIds.SETUP_RENAME).assertIsNotEnabled()
    }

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
                "Press and hold L1 for previous, R1 for next and A for navigation mode.",
                substring = true,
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
    @Config(qualifiers = "+notnight")
    fun aPressShowsInLightMode() {
        show(SetupFixtures.test(lit = setOf(SlotIcon.A)))
        compose.onNodeWithText("Test").performClick()
        assertEquals(TileLook.LIT, look(SlotIcon.A))
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_test_light.png")
    }

    @Test
    fun pressesLightOnlyWhileTestingAndAnExitRequestEndsIt() {
        show(SetupFixtures.test(lit = setOf(SlotIcon.A)))
        compose.onNodeWithText("Hold Select + Start to Exit").assertDoesNotExist()
        assertEquals(TileLook.IDLE, look(SlotIcon.A))
        compose.onNodeWithText("Test").performClick()
        assertEquals(TileLook.LIT, look(SlotIcon.A))
        assertEquals(TileLook.IDLE, look(SlotIcon.B))
        tile(SlotIcon.LEFT_STICK_CLICK).assertTextContains("Left Stick")
        tile(SlotIcon.LEFT_STICK_CLICK).assert(hasText("Press", substring = true).not())
        tile(SlotIcon.RIGHT_STICK_CLICK).assertTextContains("Right Stick")
        compose.onNodeWithText("Hold Select + Start to Exit").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_test.png")
        set { testState = testState.copy(exitRequested = true) }
        compose.onNodeWithText("Hold Select + Start to Exit").assertDoesNotExist()
        assertEquals(listOf("test", "endTest"), calls)
    }

    @Test
    fun losingTheMonitorWhileTestingEndsTheTest() {
        show()
        compose.onNodeWithText("Test").performClick()
        set { testState = testState.copy(blocker = MappingBlocker.TestNeedsForwarding) }
        assertEquals(listOf("test", "endTest"), calls)
    }

    @Test
    fun aDisconnectedControllerCannotBeTestedOrMappedUntilItReturns() {
        show()
        compose.onNodeWithText("Press to Map").requestFocus()

        set { disconnected = true }
        compose.mainClock.advanceTimeBy(2_000)

        compose.onNodeWithText("This controller is disconnected.").assertExists()
        compose.onNodeWithText("Test").assertIsNotEnabled()
        compose.onNodeWithText("Press to Map").assertIsNotEnabled()
        compose.onNode(isFocused()).assertExists()

        set { disconnected = false }

        compose.onNodeWithText("This controller is disconnected.").assertDoesNotExist()
        compose.onNodeWithText("Test").assert(isEnabled())
        compose.onNodeWithText("Press to Map").assert(isEnabled())
    }

    @Test
    fun losingTheControllerEndsTheTestAndStopsPressToMapListening() {
        show()
        compose.onNodeWithText("Test").performClick()
        set { disconnected = true }
        assertEquals(listOf("test", "endTest"), calls)

        calls.clear()
        set { wizard = SetupFixtures.mapping() }

        assertEquals(listOf("pause"), calls)
        compose.onNodeWithText("This controller is disconnected.").assertExists()
    }

    @Test
    fun leavingTheAppSaysTheScreenIsNoLongerShowing() {
        show()
        assertEquals(listOf(true), shown)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(listOf(true, false), shown)
    }

    @Test
    fun theResetQuestionTakesTheFocus() {
        show()
        compose.onNodeWithTag(RESET_FOOTER_TAG).performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag(RESET_CONFIRM_TAG).assertIsFocused()
    }

    // What a key does inside the menu cannot be shown here: nothing in a popup takes focus.
    @Test
    fun anOpenMenuTakesTheInjectedKeysAndClosingItLeavesTheFocusOnItsSelect() {
        val bridge = GamepadBridge()
        compose.setContent {
            DockDoctorTheme {
                CompositionLocalProvider(LocalGamepadBridge provides bridge) {
                    ControllerSetupScreen(testState, wizard, remap, actions)
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag(PRESET_FIELD_TAG).requestFocus()
        compose.onNodeWithTag(PRESET_FIELD_TAG).performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag(presetTag(0)).assertExists()
        assertNotNull(bridge.topWindow)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(2_000)

        assertNull(bridge.topWindow)
        compose.onNodeWithTag(PRESET_FIELD_TAG).assertIsFocused()
    }

    @Test
    fun downFromAColumnReachesDoneWhileNavigating() {
        wizard = SetupFixtures.mapping(paused = true)
        show()
        tile(SlotIcon.DPAD_UP).requestFocus()
        repeat(TILES_IN_A_COLUMN) { press(Key.DirectionDown) }
        compose.onNodeWithText("Done").assertIsFocused()
    }

    @Test
    fun aTapOnABlankPartOfSetupDoesNotReachWhatItCovers() {
        var taps = 0
        compose.setContent {
            DockDoctorTheme {
                Box {
                    Box(Modifier.fillMaxSize().clickable { taps++ })
                    ControllerSetupScreen(testState, wizard, remap, actions)
                }
            }
        }
        compose.onRoot().performTouchInput { click(Offset(2f, 2f)) }
        compose.waitForIdle()
        assertEquals(0, taps)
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
        layout.assertTextContains("Offset")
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

    // A is saved as B, so its tile is a changed one.
    @Test
    fun aChangedTileStaysGreenUnderAnOpenMenuOrList() {
        show()
        assertEquals(changedGreen, tileTextColour(SlotIcon.A))
        tile(SlotIcon.LEFT_STICK_CLICK).performClick()
        compose.onNodeWithTag(stickPartTag(RoleTarget(GamepadRole.LEFTY, -1))).assertExists()
        assertEquals(changedGreen, tileTextColour(SlotIcon.A))
        set { remap = remap.copy(picking = RoleTarget(GamepadRole.LEFTY, -1)) }
        assertEquals(changedGreen, tileTextColour(SlotIcon.A))
    }

    // DockColors.statusGood.
    private val changedGreen = Color(0xFF4CB782)

    private fun tileTextColour(icon: SlotIcon): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNode(hasText("B Button") and hasAnyAncestor(hasTestTag(calloutTileTag(icon))), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts
            .single()
            .layoutInput.style.color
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
        // Each row says which part of the pad it is, and each choice speaks its full name.
        listOf("Face", "Shoulders", "D-Pad", "Left Stick", "Right Stick", "Other", "System").forEach {
            // A tile behind the sheet may say the same.
            val labels =
                compose.onAllNodesWithText(it).fetchSemanticsNodes().filter { node ->
                    node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("callout:") != true
                }
            assertEquals(it, 1, labels.size)
        }
        compose
            .onNodeWithTag(choiceTag(RoleTarget(GamepadRole.LEFTY, -1)))
            .assertContentDescriptionEquals("Left Stick Up")
        compose
            .onNodeWithTag(choiceTag(RoleTarget(GamepadRole.RIGHTSTICK)))
            .assertContentDescriptionEquals("Right Stick Press")
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.SYSTEM_HOME))).assertContentDescriptionEquals("Home")
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.SYSTEM_BACK))).assertContentDescriptionEquals("Back")
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).performClick()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.Y))).performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(DONE_CHOICE_TAG).performClick()
        assertEquals(listOf("pick:Y"), calls)
    }

    @Test
    fun aTileSaysItsControlAndWhatAChangedOneDoes() {
        show()
        tile(SlotIcon.LEFT_BUMPER).assertContentDescriptionEquals("Left Bumper")
        tile(SlotIcon.A).assertContentDescriptionEquals("A Button, acts as B Button")
    }

    // A is saved as B; this walk then sets it with its own button, which replaces that.
    @Test
    fun aTileSetInPressToMapSaysWhatWasPressedNotTheSavedRemap() {
        wizard = SetupFixtures.mapping(index = 1)
        show()
        tile(SlotIcon.A).assertContentDescriptionEquals("A Button")
    }

    @Test
    fun aStickTileSaysWhenItWasChanged() {
        remap =
            SetupFixtures.remap(remaps = Remaps().with(RoleTarget(GamepadRole.RIGHTX, 1), RoleTarget(GamepadRole.A)))
        show()
        tile(SlotIcon.RIGHT_STICK_CLICK).assertContentDescriptionEquals("Right Stick, changed")
        tile(SlotIcon.LEFT_STICK_CLICK).assertContentDescriptionEquals("Left Stick")
    }

    @Test
    fun rightOnARowsLastChoiceStaysThere() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        for (last in listOf(GamepadRole.RIGHTSTICK, GamepadRole.Y, GamepadRole.SYSTEM_BACK)) {
            val cell = compose.onNodeWithTag(choiceTag(RoleTarget(last)))
            cell.requestFocus()
            press(Key.DirectionRight)
            cell.assertIsFocused()
        }
    }

    @Test
    fun theDrawingStaysInPlaceBetweenModes() = drawingStaysInPlace()

    @Test
    @Config(fontScale = 1.3f)
    fun theDrawingStaysInPlaceWithLargeText() = drawingStaysInPlace()

    @Test
    fun theDrawingStaysInPlaceBetweenModesWithRearButtons() = drawingStaysInPlace(rear = true)

    private fun drawingStaysInPlace(rear: Boolean = false) {
        if (rear) show(SetupFixtures.rearTest(), rearKeys = true) else show()

        fun top() = tile(SlotIcon.A).fetchSemanticsNode().positionInRoot.y
        val browsing = top()
        set { wizard = SetupFixtures.mapping(index = 5, paused = true) }
        assertEquals(browsing, top(), 0.5f)
        set { wizard = WizardUiState(open = true, loading = true) }
        assertEquals(browsing, top(), 0.5f)
        set { wizard = WizardUiState() }
        compose.onNodeWithText("Test").performClick()
        compose.waitForIdle()
        assertEquals(browsing, top(), 0.5f)
    }

    private fun boundsOf(icon: SlotIcon) = tile(icon).fetchSemanticsNode().boundsInRoot

    private fun assertNoTileIsCoveredOrOffScreen() {
        val screen =
            compose
                .onAllNodes(isRoot())
                .onLast()
                .fetchSemanticsNode()
                .boundsInRoot
        val all = (LEFT_TILES + RIGHT_TILES + BOTTOM_TILES).distinct().map { it to boundsOf(it) }
        all.forEachIndexed { index, (icon, box) ->
            assertTrue("$icon is off screen", box.left >= screen.left && box.right <= screen.right)
            assertTrue("$icon is off screen", box.top >= screen.top && box.bottom <= screen.bottom)
            all.drop(index + 1).forEach { (other, its) ->
                assertFalse("$icon covers $other", box.overlaps(its))
            }
        }
    }

    /** Names about as long as a tile can carry, the rear buttons' own tiles among them. */
    private val longNames =
        Remaps(
            mapOf(
                GamepadRole.M2 to RoleTarget(GamepadRole.LEFTSTICK),
                GamepadRole.M1 to RoleTarget(GamepadRole.RIGHTSTICK),
                GamepadRole.DPDOWN to RoleTarget(GamepadRole.LEFTY, 1),
                GamepadRole.DPRIGHT to RoleTarget(GamepadRole.LEFTX, 1),
                GamepadRole.A to RoleTarget(GamepadRole.RIGHTX, 1),
            ),
        )

    private fun showRear(layout: PadLayout = PadLayout.OFFSET) =
        show(
            SetupFixtures.rearTest(),
            rearKeys = true,
            layout = layout,
            pads = listOf(SetupPadChoice(1, "Pad", rename = RenameTarget("uniq/aa", "Pad", "Pad"))),
        )

    @Test
    fun offsetTheRearButtonsAreARowUnderTheColumnsLeftHandFirst() {
        showRear()
        tile(SlotIcon.M1).assertTextContains("Right Rear Paddle")
        tile(SlotIcon.M2).assertTextContains("Left Rear Paddle")
        val m2 = boundsOf(SlotIcon.M2)
        assertEquals(m2.top, boundsOf(SlotIcon.M1).top, 0.5f)
        assertTrue("the left hand's button stands left", m2.right < boundsOf(SlotIcon.M1).left)
        assertTrue("under both columns", m2.top >= boundsOf(SlotIcon.DPAD_DOWN).bottom)
        assertEquals("the column is straight", rightOfMiddle(), boundsOf(SlotIcon.LEFT_TRIGGER).right, 0.5f)
        assertNoTileIsCoveredOrOffScreen()
    }

    private fun rightOfMiddle() = boundsOf(SlotIcon.DPAD_UP).right

    @Test
    fun sideBySideTheRearButtonsEndTheirHandsColumns() {
        showRear(PadLayout.SYMMETRIC)
        val m2 = boundsOf(SlotIcon.M2)
        assertEquals(m2.top, boundsOf(SlotIcon.M1).top, 0.5f)
        assertTrue("under its column", m2.top >= boundsOf(SlotIcon.LEFT_STICK_CLICK).bottom)
        assertTrue("under its column", boundsOf(SlotIcon.M1).top >= boundsOf(SlotIcon.RIGHT_STICK_CLICK).bottom)
        assertTrue("the columns bow in at their ends", m2.right > rightOfMiddle())
        assertTrue("the columns bow in at their ends", boundsOf(SlotIcon.LEFT_TRIGGER).right > rightOfMiddle())
        assertNoTileIsCoveredOrOffScreen()
    }

    @Test
    @Config(fontScale = 1.3f)
    fun offsetLongNamesFitAtLargeText() {
        remap = SetupFixtures.remap(longNames)
        showRear()
        assertNoTileIsCoveredOrOffScreen()
    }

    @Test
    @Config(fontScale = 1.3f)
    fun sideBySideLongNamesFitAtLargeText() {
        remap = SetupFixtures.remap(longNames)
        showRear(PadLayout.SYMMETRIC)
        assertNoTileIsCoveredOrOffScreen()
    }

    private fun lowestOf(column: List<SlotIcon>) =
        column.filter { it != SlotIcon.VIEW && it != SlotIcon.MENU }.maxBy { boundsOf(it).top }

    @Test
    fun theDpadGoesDownThroughTheRearButtonsAndBackUp() {
        showRear()
        val lowest = lowestOf(LEFT_TILES)
        tile(lowest).requestFocus()
        press(Key.DirectionDown)
        tile(SlotIcon.M2).assertIsFocused()
        press(Key.DirectionRight)
        tile(SlotIcon.M1).assertIsFocused()
        press(Key.DirectionLeft)
        tile(SlotIcon.M2).assertIsFocused()
        press(Key.DirectionUp)
        tile(lowest).assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        compose.onNodeWithTag(LAYOUT_FIELD_TAG).assertIsFocused()
        press(Key.DirectionUp)
        tile(SlotIcon.M2).assertIsFocused()
    }

    @Test
    fun theDpadWalksTheRightColumnAndTheFooterOfTheRearButtons() {
        showRear()
        val lowest = lowestOf(RIGHT_TILES)
        tile(lowest).requestFocus()
        press(Key.DirectionDown)
        tile(SlotIcon.M1).assertIsFocused()
        press(Key.DirectionUp)
        tile(lowest).assertIsFocused()
        for (footer in listOf(TestIds.SETUP_CLOSE, RESET_FOOTER_TAG, TestIds.SETUP_RENAME)) {
            compose.onNodeWithTag(footer).requestFocus()
            press(Key.DirectionUp)
            tile(SlotIcon.M1).assertIsFocused()
        }
    }

    @Test
    fun upFromPressToMapsFooterReturnsToARearButton() {
        wizard = SetupFixtures.mapping(index = 5, paused = true)
        showRear()
        tile(SlotIcon.M1).requestFocus()
        press(Key.DirectionDown)
        tile(SlotIcon.M1).assertIsNotFocused()
        press(Key.DirectionUp)
        tile(SlotIcon.M1).assertIsFocused()
    }

    @Test
    fun sideBySideTheDpadReachesTheRearButtonsAtTheFootOfEachColumn() {
        showRear(PadLayout.SYMMETRIC)
        tile(SlotIcon.LEFT_STICK_CLICK).requestFocus()
        press(Key.DirectionDown)
        tile(SlotIcon.M2).assertIsFocused()
        press(Key.DirectionRight)
        tile(SlotIcon.M1).assertIsFocused()
        press(Key.DirectionUp)
        tile(SlotIcon.RIGHT_STICK_CLICK).assertIsFocused()
        compose.onNodeWithTag(TestIds.SETUP_CLOSE).requestFocus()
        press(Key.DirectionUp)
        tile(SlotIcon.M1).assertIsFocused()
    }

    @Test
    fun aPadsOwnPaddleIsNamedAsTheRearButtonItPresses() {
        val step = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.A }
        val walk = SetupFixtures.mapping(index = step + 1)
        wizard =
            walk.copy(
                wizard = walk.wizard.copy(pressed = mapOf(GamepadRole.A to CaptureResult.Button(PADDLE))),
            )
        val traits = odinFallbackTraits()
        val meaning =
            ControllerMeaning(
                ControllerMapping(listOf(Binding(ControlRef.button(PADDLE), ControlRef.button(0x135)))),
                traits.axes,
                traits.axes,
                SetupFixtures.rearSlots,
            )
        show(SetupFixtures.rearTest().copy(meaning = meaning), rearKeys = true)
        tile(SlotIcon.A).assertTextContains("Right Rear Paddle")
    }

    @Test
    fun sideBySideAControllerWithoutRearButtonsKeepsTheDrawingWhereItIs() {
        showRear(PadLayout.SYMMETRIC)
        val first = boundsOf(SlotIcon.A)
        set { testState = SetupFixtures.test() }
        tile(SlotIcon.M1).assertDoesNotExist()
        assertEquals(first, boundsOf(SlotIcon.A))
    }

    @Test
    fun aControllerWithoutRearButtonsKeepsTheDrawingWhereItIs() {
        show(SetupFixtures.rearTest(), rearKeys = true)
        val first = boundsOf(SlotIcon.A)
        set { testState = SetupFixtures.test() }
        tile(SlotIcon.M1).assertDoesNotExist()
        assertEquals(first, boundsOf(SlotIcon.A))
    }

    @Test
    fun theRearButtonsAreThereDimmedWhileTheControllerIsRead() {
        show(SetupFixtures.test().copy(slots = emptyList()), rearKeys = true)
        assertEquals(TileLook.DIM, look(SlotIcon.M1))
        val loading = boundsOf(SlotIcon.M1)
        set { testState = SetupFixtures.rearTest() }
        assertEquals(loading.top, boundsOf(SlotIcon.M1).top, 0.5f)
    }

    @Test
    fun anotherPlayerHasTheRearButtonsToo() {
        remap = SetupFixtures.remap(Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.M1))))
        show(SetupFixtures.test().copy(slots = emptyList()), setupPlayer = 2, rearKeys = true)
        assertEquals(TileLook.DIM, look(SlotIcon.M1))
        tile(SlotIcon.A).assertTextContains("Right Rear Paddle")
    }

    @Test
    fun theChangeSheetOffersTheRearButtons() {
        remap = SetupFixtures.remap(picking = GamepadRole.A).copy(choices = remapChoices(SetupFixtures.rearSlots))
        show(SetupFixtures.rearTest(), rearKeys = true)
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.M2))).performClick()
        compose.onNodeWithTag(DONE_CHOICE_TAG).performClick()
        assertEquals(listOf("pick:M2"), calls)
    }

    @Test
    fun theChangeSheetSaysWhichChoiceIsSelected() {
        remap = SetupFixtures.remap(picking = GamepadRole.A)
        show()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).assertIsNotSelected().performClick()
        compose.onNodeWithTag(choiceTag(RoleTarget(GamepadRole.X))).assertIsSelected()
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
        compose.onNode(hasText("Reset").and(isEnabled())).performClick()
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
        tile(SlotIcon.A).assertExists()
        tile(SlotIcon.LEFT_TRIGGER).assertTextContains("Left Trigger")
    }

    @Test
    fun browseLoadingShowsTheSameDimmedTiles() {
        show(SetupFixtures.test().copy(slots = emptyList()))
        compose.onNodeWithText("Reading the controller…").assertExists()
        tile(SlotIcon.A).assertTextContains("B Button")
        tile(SlotIcon.LEFT_TRIGGER).assertTextContains("Left Trigger")
        tile(SlotIcon.LEFT_STICK_CLICK).assertTextContains("Left Stick")
        listOf(SlotIcon.A, SlotIcon.LEFT_TRIGGER, SlotIcon.LEFT_STICK_CLICK).forEach {
            assertEquals(TileLook.DIM, look(it))
        }
    }

    /** How far down each tile is on the frame now showing, before anything still loading can arrive. */
    private fun tileTops(): Map<SlotIcon, Float> =
        (LEFT_TILES + RIGHT_TILES).associateWith { tile(it).fetchSemanticsNode().boundsInRoot.top }

    @Test
    fun theDrawingStaysPutFromTheFirstFrameOn() {
        compose.mainClock.autoAdvance = false
        testState = SetupFixtures.test().copy(slots = emptyList())
        compose.setContent { DockDoctorTheme { ControllerSetupScreen(testState, wizard, remap, actions) } }
        val first = tileTops()

        testState = SetupFixtures.test()
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
        val read = tileTops()
        compose.mainClock.advanceTimeBy(2_000)

        assertEquals("the controller being read", first, read)
        assertEquals("settled", first, tileTops())
    }

    @Test
    fun pressToMapStaysPutOnceTheControllerIsRead() {
        compose.mainClock.autoAdvance = false
        wizard = SetupFixtures.mapping().copy(loading = true)
        compose.setContent { DockDoctorTheme { ControllerSetupScreen(testState, wizard, remap, actions) } }
        compose.mainClock.advanceTimeBy(2_000)
        val loading = tileTops()

        wizard = SetupFixtures.mapping()
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()

        assertEquals(loading, tileTops())
    }

    @Test
    fun aHoldShowsWhereItLeadsBesideItsBar() {
        wizard = SetupFixtures.mapping().copy(held = CaptureResult.Button(0x13c), holdCycle = 0, holdCycleMs = 450)
        show()
        compose.onNodeWithText("Navigate").assertExists()
        // Never the held control's own name.
        compose.onNodeWithText("HOME").assertDoesNotExist()
        set { wizard = SetupFixtures.mapping() }
        compose.onNodeWithText("Navigate").assertDoesNotExist()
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
    fun mapAllShowsTheStepAndProgress() {
        wizard = SetupFixtures.mapping(index = 5)
        show()
        compose.onNodeWithText("Press Right Bumper on the Controller").assertExists()
        compose.onNodeWithText("6 of 24").assertExists()
        // The short mark stays the control's own. The long label is the button this walk pressed.
        tile(SlotIcon.LEFT_BUMPER).assertTextContains("Left Bumper")
        tile(SlotIcon.LEFT_STICK_CLICK).assertTextContains("Left Stick")
        // Not set in this walk: the mark stays, and the tile is dimmed rather than replaced with a dash.
        tile(SlotIcon.VIEW).assertTextContains("SEL")
        tile(SlotIcon.A).assertTextContains("A")
        assertEquals(TileLook.TARGET, look(SlotIcon.RIGHT_BUMPER))
        // Set in this walk: no longer dimmed.
        assertEquals(TileLook.IDLE, look(SlotIcon.A))
        assertEquals(TileLook.DIM, look(SlotIcon.VIEW))
    }

    @Test
    fun aTriggerOnAnAxisOnlyTheProfileNamesShowsItsUsualName() {
        val step = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.LEFTTRIGGER }
        val walk = SetupFixtures.mapping(index = step + 1)
        wizard =
            walk.copy(
                wizard =
                    walk.wizard.copy(
                        pressed =
                            walk.wizard.pressed +
                                (GamepadRole.LEFTTRIGGER to CaptureResult.Press(true, 0x02, 1, true)),
                    ),
            )
        val traits = odinFallbackTraits()
        val test =
            SetupFixtures.test().copy(
                meaning =
                    ControllerMeaning(
                        ControllerMapping(listOf(Binding(ControlRef.half(0x02, 1), ControlRef.half(0x0a, 1)))),
                        setOf(0x00, 0x01, 0x02, 0x05),
                        traits.axes,
                        mappingSlots(traits),
                    ),
            )
        show(test)
        tile(SlotIcon.LEFT_TRIGGER).assertTextContains("Left Trigger")
    }

    @Test
    fun aSavedMappingStaysDimmedUntilThisWalkSetsIt() {
        val saved = SetupFixtures.mapping(index = 5)
        wizard =
            saved.copy(
                wizard = saved.wizard.copy(index = 0, fresh = emptySet()),
            )
        show()
        compose.onNodeWithText("1 of 24").assertExists()
        // The saved mark stays. Green is only for a control this walk has set.
        tile(SlotIcon.A).assertTextContains("A")
        tile(SlotIcon.LEFT_BUMPER).assertTextContains("Left Bumper")
        assertEquals(TileLook.DIM, look(SlotIcon.LEFT_BUMPER))
        assertEquals(TileLook.DIM, look(SlotIcon.VIEW))
    }

    @Test
    fun navigatingOffersTheWaysOnAndATileRedoesItsControl() {
        wizard = SetupFixtures.mapping(index = 5, paused = true)
        show()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_map_paused.png")
        compose.onNodeWithText("Next Up: Right Bumper").assertExists()
        compose
            .onNodeWithText(
                "Use the D-pad in navigation mode to make a selection. Press B to map more buttons.",
                substring = true,
            ).assertExists()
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
        tile(SlotIcon.LEFT_STICK_CLICK).assertTextContains("Left Stick")
        tile(SlotIcon.LEFT_STICK_CLICK).assert(hasText("L3", substring = true).not())
        tile(SlotIcon.A).performClick()
        assertEquals(listOf("redo:A"), calls)
    }

    @Test
    fun eachStickAsksForAllFourDirectionsThenItsClick() {
        val leftX = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.LEFTX }
        val titles =
            listOf(
                "Left Stick Right",
                "Left Stick Left",
                "Left Stick Down",
                "Left Stick Up",
                "Left Stick Press",
            )
        wizard = SetupFixtures.mapping(index = leftX)
        show()
        titles.forEachIndexed { offset, title ->
            set { wizard = SetupFixtures.mapping(index = leftX + offset) }
            compose.onAllNodesWithText(title).assertCountEquals(2)
            tile(SlotIcon.LEFT_STICK_CLICK).assertTextContains(title)
        }
        tile(SlotIcon.LEFT_STICK_CLICK).performClick()
        assertEquals(listOf("redo:LEFTSTICK"), calls)
    }

    @Test
    fun aFinishedMapAllGoesStraightBackToTheController() {
        wizard = SetupFixtures.mapping(index = 5).copy(saved = true)
        show()
        set { wizard = WizardUiState() }
        compose.onNodeWithText("8BitDo N30 Pro 2").assertExists()
        compose.onNodeWithText("Press to Map").assertExists()
    }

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
    fun customRemapsShowAsCustomAndResetAppliesAtOnce() {
        show()
        field().assertTextContains("Custom")
        field().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(presetTag(3)).assertTextContains("Custom", substring = true)
        compose.onNodeWithText("Factory Default").assertDoesNotExist()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag(RESET_FOOTER_TAG).performClick()
        compose.onNodeWithText("Reset this controller?").assertExists()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(RESET_CONFIRM_TAG).performClick()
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
    fun thePadCanBeSwitchedWhileTesting() {
        val picked = mutableListOf<Int>()
        show(
            pads = listOf(SetupPadChoice(1, "Pad (B2:C3)"), SetupPadChoice(2, "Pad (D4:E5)")),
            onSelectPad = { picked += it },
        )
        compose.onNodeWithText("Test").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Pad (B2:C3)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Pad (D4:E5)").performClick()

        assertEquals(listOf(2), picked)
    }

    @Test
    fun theTitleSwitchesToAnotherAssignedPad() {
        val picked = mutableListOf<Int>()
        show(
            pads =
                listOf(
                    SetupPadChoice(1, "8BitDo N30 Pro 2"),
                    SetupPadChoice(2, "Xbox Wireless Controller"),
                ),
            onSelectPad = { picked += it },
        )
        compose.onNodeWithText("8BitDo N30 Pro 2").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Xbox Wireless Controller").performClick()
        assertEquals(listOf(2), picked)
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

    private companion object {
        const val PADDLE = 0x2c0

        const val TILES_IN_A_COLUMN = 10
    }
}
