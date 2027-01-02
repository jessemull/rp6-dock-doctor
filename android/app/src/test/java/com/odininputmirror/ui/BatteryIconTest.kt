package com.odininputmirror.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.odininputmirror.data.PadBattery
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatteryIconTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun eachQuarterBegunFillsAChunk() {
        val chunks = listOf(0, 1, 15, 25, 26, 50, 51, 75, 76, 100).associateWith(::batteryChunks)

        assertEquals(
            mapOf(0 to 1, 1 to 1, 15 to 1, 25 to 1, 26 to 2, 50 to 2, 51 to 3, 75 to 3, 76 to 4, 100 to 4),
            chunks,
        )
    }

    @Test
    fun theColourChangesAtHalfAndAtLow() {
        val charges = listOf(null, 0, 15, 16, 50, 51, 100).associateWith(::batteryCharge)

        assertEquals(
            mapOf(
                null to BatteryCharge.Unknown,
                0 to BatteryCharge.Low,
                15 to BatteryCharge.Low,
                16 to BatteryCharge.Half,
                50 to BatteryCharge.Half,
                51 to BatteryCharge.Good,
                100 to BatteryCharge.Good,
            ),
            charges,
        )
    }

    @Test
    fun theDockTabSaysThePercentageOrThatThereIsNoneOnceKnown() {
        val mirror =
            MirrorUiState(
                loading = false,
                docked = true,
                enabled = true,
                dockPads =
                    listOf(
                        DockPlayer(1, "Blue Xbox", battery = PadBattery(100)),
                        DockPlayer(2, "8BitDo", PadBattery(null)),
                        DockPlayer(3, "New"),
                    ),
            )
        compose.setContent { DockDoctorTheme { DockStatusTable(dockStatus(mirror, masterEnabled = true)) } }

        compose.onNodeWithText("Player 1: Blue Xbox · 100%").assertExists()
        compose.onNodeWithText("Player 2: 8BitDo · No Battery Info").assertExists()
        compose.onNodeWithText("Player 3: New").assertExists()
    }
}
