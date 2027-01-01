package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.data.PadBattery
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class ControllerSlotCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val mine =
        ControllerDevice(
            name = "My Pad",
            path = "/dev/input/event8",
            guid = "g",
            controllerNumber = 2,
            stableId = "uniq/aa",
        )
    private val other = mine.copy(name = "Other Pad", path = "/dev/input/event9", stableId = "uniq/bb")
    private val away = AwayPad("uniq/cc", "Couch Pad")
    private val calls = mutableListOf<String>()

    private var row by mutableStateOf(row("uniq/aa", "My Pad", connected = true))
    private var choices by mutableStateOf(SlotChoices(listOf(mine, other), listOf(away)))
    private var batteries by mutableStateOf(emptyMap<String, PadBattery>())
    private var pending by mutableStateOf<PendingSlotFocus?>(null)
    private lateinit var inputMode: InputModeManager

    private fun row(
        id: String,
        name: String,
        connected: Boolean,
        index: Int = 1,
    ) = ControllerSlotRow(
        index = index,
        stableId = id,
        displayName = name,
        connected = connected,
        canMoveUp = id.isNotBlank(),
        canMoveDown = id.isNotBlank(),
        rename = renameTarget(id, name, emptyMap()),
    )

    private fun text(
        id: Int,
        vararg args: Any,
    ) = compose.activity.getString(id, *args)

    private fun show(width: Int = 640) {
        compose.setContent {
            inputMode = LocalInputModeManager.current
            DockDoctorTheme {
                CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                    Box(Modifier.width(width.dp)) {
                        ControllerSlotCard(
                            row = row,
                            choices = choices,
                            padLabels = emptyMap(),
                            batteries = batteries,
                            pressedButton = null,
                            busy = false,
                            pendingFocus = pending,
                            onPendingFocusConsumed = { calls += "focused" },
                            actions =
                                SlotActions(
                                    onSelectDevice = { calls += "device ${it?.name}" },
                                    onSelectAway = { calls += "away ${it.name}" },
                                    onMoveUp = { calls += "up" },
                                    onMoveDown = { calls += "down" },
                                    onRename = { calls += "rename" },
                                    onMapButtons = { calls += "map" },
                                ),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun theBatteryShowsBesideTheTitleAndNotInTheMenu() {
        show()
        compose.onNodeWithContentDescription("Battery", substring = true).assertDoesNotExist()

        batteries = mapOf("uniq/aa" to PadBattery(80), "uniq/bb" to PadBattery(15))
        val battery = compose.onNodeWithContentDescription("Battery 80%").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Controller 2").fetchSemanticsNode().boundsInRoot
        assertTrue("$battery $title", battery.left >= title.right && battery.center.y in title.top..title.bottom)
        open("My Pad")
        compose.onNodeWithContentDescription("Battery 15%", substring = true).assertDoesNotExist()
    }

    @Test
    fun aPadWithNoLevelSaysSo() {
        batteries = mapOf("uniq/aa" to PadBattery(null))
        show()

        compose.onNodeWithContentDescription("No Battery Info").assertExists()
    }

    @Test
    fun anOffPadShowsNoBattery() {
        batteries = mapOf("uniq/cc" to PadBattery(80))
        row = row("uniq/cc", "Couch Pad", connected = false)
        show()

        compose.onNodeWithContentDescription("Battery", substring = true).assertDoesNotExist()
    }

    private fun open(label: String) = compose.onNode(hasText(label) and hasClickAction()).performClick()

    private fun pick(label: String) = open(label)

    @Test
    fun theMenuAssignsAnotherPadOrNone() {
        show()

        open("My Pad")
        pick("Other Pad")
        compose.waitForIdle()
        open("My Pad")
        pick(text(R.string.controllers_none))

        assertEquals(listOf("device Other Pad", "device null"), calls)
    }

    @Test
    fun aPairedPadThatIsOffCanStillBePicked() {
        show()

        open("My Pad")
        pick("Couch Pad")

        assertEquals(listOf("away Couch Pad"), calls)
    }

    @Test
    fun pickingTheSlotsOwnAwayPadChangesNothing() {
        row = row("uniq/dd", "Gone Pad", connected = false)
        show()

        open("Gone Pad")
        val inMenu = compose.onAllNodes(hasText("Gone Pad") and hasClickAction())
        inMenu[inMenu.fetchSemanticsNodes().lastIndex].performClick()
        compose.waitForIdle()

        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText(text(R.string.controllers_none)).assertDoesNotExist()
    }

    @Test
    fun anEmptySlotWithNothingToPickSaysToConnectOne() {
        row = row("", "", connected = false)
        choices = SlotChoices(emptyList(), emptyList())
        show()

        compose.onNodeWithText(text(R.string.controllers_connect_a_controller_to_your)).performClick()

        compose.onNodeWithText(text(R.string.controllers_none)).assertDoesNotExist()
    }

    @Test
    fun theArrowsAndMapButtonActOnTheSlot() {
        show(width = 420)

        compose.onNodeWithContentDescription(text(R.string.controllers_move_up, 2)).performClick()
        compose.onNodeWithContentDescription(text(R.string.controllers_move_down, 2)).performClick()
        compose.onNodeWithContentDescription(text(R.string.controllers_map_buttons_open, 2)).performClick()

        assertEquals(listOf("up", "down", "map"), calls)
    }

    @Test
    fun aPadThatIsOffCanBeRenamedAndAnEmptySlotCannot() {
        row = row("uniq/dd", "Gone Pad", connected = false)
        show()

        compose.onNodeWithContentDescription(text(R.string.controllers_map_buttons_open, 2)).performClick()
        compose.onNodeWithContentDescription(text(R.string.controllers_rename_open, 2)).performClick()
        assertEquals(listOf("rename"), calls)

        row = row("", "", connected = false)
        compose.waitForIdle()
        compose
            .onNodeWithContentDescription(text(R.string.controllers_rename_open, 2))
            .assertIsNotEnabled()
            .performClick()
        assertEquals(listOf("rename"), calls)
    }

    @Test
    fun focusReturnsToTheControlThatMovedTheSlot() {
        show()
        // Buttons take focus only under a D-pad or keyboard.
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }

        pending = PendingSlotFocus(1, SlotFocusTarget.Down)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(text(R.string.controllers_move_down, 2)).assertIsFocused()

        pending = PendingSlotFocus(1, SlotFocusTarget.Up)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(text(R.string.controllers_move_up, 2)).assertIsFocused()
        assertEquals(listOf("focused", "focused"), calls)
    }
}
