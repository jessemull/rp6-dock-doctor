package com.odininputmirror.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A press on a slot's pad shows a Pressed badge beside the slot's title for a moment. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class PressedBadgeTest {
    @get:Rule
    val compose = createComposeRule()

    private val padId = "uniq/aa:bb:cc:11:00:01"
    private var pressed by mutableStateOf<PressedButton?>(null)

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            DockDoctorTheme {
                ControllerSlotCard(
                    row = ControllerSlotRow(1, padId, "8BitDo N30 Pro 2", true, canMoveUp = true, canMoveDown = false),
                    choices = SlotChoices(emptyList(), emptyList()),
                    padLabels = emptyMap(),
                    batteries = emptyMap(),
                    pressedButton = pressed,
                    busy = false,
                    pendingFocus = null,
                    onPendingFocusConsumed = {},
                    actions =
                        SlotActions(
                            onSelectDevice = {},
                            onSelectAway = {},
                            onMoveUp = {},
                            onMoveDown = {},
                            onRename = {},
                        ),
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun press(button: PressedButton) {
        pressed = button
        Snapshot.sendApplyNotifications()
    }

    private fun badges() = compose.onAllNodesWithText("Pressed").fetchSemanticsNodes().size

    @Test
    fun aPressShowsTheBadgeForAMomentThenItFades() {
        show()
        assertEquals(0, badges())
        press(PressedButton(padId, 1))
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, badges())

        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(0, badges())
    }

    // Every card is there before a press, and an animation runs all of them for a third of a second.
    @Test
    fun aCardNobodyPressedAnimatesNothing() {
        show()
        val opened = compose.mainClock.currentTime
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(compose.mainClock.currentTime - opened < 100)
    }

    @Test
    fun aPressBelongsToItsOwnCardOnly() {
        val row = ControllerSlotRow(1, padId, "Pad", true, canMoveUp = true, canMoveDown = false)
        assertTrue(PressedButton(padId, 1).isOn(row))
        assertFalse(PressedButton("uniq/aa:bb:cc:33:00:63", 1).isOn(row))
        assertFalse(PressedButton("", 1).isOn(row.copy(stableId = "")))
    }

    @Test
    fun pressingAgainKeepsTheBadgeUp() {
        show()
        press(PressedButton(padId, 1))
        compose.mainClock.advanceTimeBy(1_200)
        press(PressedButton(padId, 2))
        compose.mainClock.advanceTimeBy(1_200)
        assertEquals(1, badges())
    }

    @Test
    fun theBadgeDoesNotChangeTheSlotsHeight() {
        show()
        val before =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .size.height
        press(PressedButton(padId, 1))
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, badges())
        assertEquals(
            before,
            compose
                .onRoot()
                .fetchSemanticsNode()
                .size.height,
        )
    }

    @Test
    fun anotherPadsPressLeavesThisSlotAlone() {
        show()
        press(PressedButton("uniq/aa:bb:cc:33:00:63", 1))
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0, badges())
    }
}
