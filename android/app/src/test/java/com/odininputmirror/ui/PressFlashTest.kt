package com.odininputmirror.ui

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A press on a slot's pad flashes the button's name beside its select, briefly, instead of outlining the row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class PressFlashTest {
    @get:Rule
    val compose = createComposeRule()

    private val padId = "uniq/e4:17:d8:8f:09:7d"
    private var pressed by mutableStateOf<PressedButton?>(null)

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            DockDoctorTheme {
                ControllerSlotCard(
                    row = ControllerSlotRow(1, padId, "8BitDo N30 Pro 2", true, canMoveUp = true, canMoveDown = false),
                    choices = SlotChoices(emptyList(), emptyList()),
                    padLabels = emptyMap(),
                    pressedButton = pressed,
                    busy = false,
                    pendingFocus = null,
                    onPendingFocusConsumed = {},
                    onSelectDevice = {},
                    onSelectAway = {},
                    onMoveUp = {},
                    onMoveDown = {},
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun press(button: PressedButton) {
        pressed = button
        Snapshot.sendApplyNotifications()
    }

    private fun shown(label: String) = compose.onAllNodesWithText(label).fetchSemanticsNodes().size

    @Test
    fun thePressedButtonShowsForAboutHalfASecondThenFades() {
        show()
        press(PressedButton(padId, "A", 1))
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("A").assertExists()

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, shown("A"))
    }

    @Test
    fun pressingAgainRestartsTheFlash() {
        show()
        press(PressedButton(padId, "A", 1))
        compose.mainClock.advanceTimeBy(400)
        press(PressedButton(padId, "A", 2))
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, shown("A"))

        press(PressedButton(padId, "Up", 3))
        compose.mainClock.advanceTimeBy(100)
        assertEquals(0, shown("A"))
        assertEquals(1, shown("Up"))
    }

    @Test
    fun anotherPadsPressDoesNotFlashThisSlot() {
        show()
        press(PressedButton("uniq/40:8e:2c:22:d3:63", "B", 1))
        compose.mainClock.advanceTimeBy(100)
        assertEquals(0, shown("B"))
    }

    @Test
    fun padButtonsAreNamedAndOtherKeysAreNot() {
        assertEquals("A", pressedButtonLabel(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals("L1", pressedButtonLabel(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals("Home", pressedButtonLabel(KeyEvent.KEYCODE_BUTTON_MODE))
        assertEquals("Up", pressedButtonLabel(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(pressedButtonLabel(KeyEvent.KEYCODE_VOLUME_UP))
    }
}
