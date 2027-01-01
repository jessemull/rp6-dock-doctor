package com.odininputmirror.ui.profile

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.roborazziSystemPropertyTaskType
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.remapChoices
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden images of the controller setup screen in each of its modes, at the handheld's size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class SetupScreenshotTest {
    @Test
    fun browse() =
        capture("setup_browse", focus = false) {
            ControllerSetupScreen(
                SetupFixtures.test(),
                WizardUiState(),
                SetupFixtures.remap(),
                SetupFixtures.actions,
            )
        }

    @Test
    fun browseSymmetric() =
        capture("setup_browse_symmetric", focus = false) {
            ControllerSetupScreen(
                SetupFixtures.test(),
                WizardUiState(),
                SetupFixtures.remap(),
                SetupFixtures.actions,
                layout = PadLayout.SYMMETRIC,
            )
        }

    @Test
    fun browseRear() = captureRear("setup_browse_rear", SetupFixtures.remap())

    @Test
    fun browseRearSymmetric() = captureRear("setup_browse_rear_symmetric", SetupFixtures.remap(), PadLayout.SYMMETRIC)

    @Test
    fun changeRear() =
        captureRear(
            "setup_change_rear",
            SetupFixtures.remap(picking = GamepadRole.A).copy(choices = remapChoices(SetupFixtures.rearSlots)),
        )

    @Test
    @Config(fontScale = 1.3f)
    fun browseRearLargeText() = captureRear("setup_browse_rear_large_text", SetupFixtures.remap())

    private fun captureRear(
        name: String,
        remap: RemapUiState,
        layout: PadLayout = PadLayout.OFFSET,
    ) = capture(name, focus = remap.picking != null) {
        ControllerSetupScreen(
            SetupFixtures.rearTest(),
            WizardUiState(),
            remap,
            SetupFixtures.actions,
            layout = layout,
            rearKeys = true,
        )
    }

    @Test
    fun change() =
        capture("setup_change") {
            ControllerSetupScreen(
                SetupFixtures.test(),
                WizardUiState(),
                SetupFixtures.remap(picking = GamepadRole.A),
                SetupFixtures.actions,
            )
        }

    @Test
    fun mapAll() =
        capture("setup_map_all") {
            ControllerSetupScreen(
                SetupFixtures.test(),
                SetupFixtures.mapping(),
                SetupFixtures.remap(),
                SetupFixtures.actions,
            )
        }

    @Test
    fun mapAllUndocked() =
        capture("setup_map_all_undocked") {
            ControllerSetupScreen(
                SetupFixtures.test(),
                SetupFixtures.mapping(index = 1),
                SetupFixtures.remap(),
                SetupFixtures.actions,
                undocked = true,
            )
        }

    @Test
    fun mapAllStick() =
        capture("setup_map_all_stick") {
            ControllerSetupScreen(
                SetupFixtures.test(),
                SetupFixtures.mapping(index = SetupFixtures.steps.indexOfFirst { it.role == GamepadRole.LEFTX }),
                SetupFixtures.remap(),
                SetupFixtures.actions,
            )
        }

    @Test
    fun browseLongTopRow() =
        capture("setup_browse_long_top", focus = false) {
            ControllerSetupScreen(
                SetupFixtures.test(),
                WizardUiState(),
                SetupFixtures.remap(
                    remaps =
                        Remaps(
                            mapOf(
                                GamepadRole.BACK to RoleTarget(GamepadRole.RIGHTSTICK),
                                GamepadRole.START to RoleTarget(GamepadRole.LEFTSTICK),
                            ),
                        ),
                ),
                SetupFixtures.actions,
            )
        }

    @Test
    @Config(qualifiers = "+notnight")
    fun browseInLight() = captureLight("setup_browse")

    @Test
    @Config(qualifiers = "+notnight")
    fun browseSymmetricInLight() = captureLight("setup_browse_symmetric", layout = PadLayout.SYMMETRIC)

    @Test
    @Config(qualifiers = "+notnight")
    fun changeInLight() = captureLight("setup_change", picking = GamepadRole.A)

    @Test
    @Config(qualifiers = "+notnight")
    fun mapAllInLight() = captureLight("setup_map_all", wizard = SetupFixtures.mapping())

    private fun captureLight(
        name: String,
        wizard: WizardUiState = WizardUiState(),
        picking: GamepadRole? = null,
        layout: PadLayout = PadLayout.OFFSET,
    ) = capture("${name}_light", focus = picking != null) {
        ControllerSetupScreen(
            SetupFixtures.test(),
            wizard,
            SetupFixtures.remap(picking = picking),
            SetupFixtures.actions,
            layout = layout,
        )
    }

    /** Without [focus] nothing can take it. The screen asks for it over a few frames, and a capture may come first. */
    @OptIn(ExperimentalTestApi::class)
    private fun capture(
        name: String,
        focus: Boolean = true,
        screen: @Composable () -> Unit,
    ) {
        val content: @Composable () -> Unit =
            if (focus) {
                screen
            } else {
                { Box(Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()) { screen() } }
            }
        // Capture does nothing unless a Roborazzi task asked for it, so compose here as well.
        if (roborazziSystemPropertyTaskType().isEnabled()) {
            captureRoboImage("src/test/screenshots/$name.png") { DockDoctorTheme { content() } }
        } else {
            runComposeUiTest {
                setContent { DockDoctorTheme { content() } }
                onRoot().assertExists()
            }
        }
    }
}

/**
 * The reading spinner never settles, so this golden is one frozen frame. It lives apart from
 * [SetupScreenshotTest]: a compose rule on that class stops the pad drawing from being captured.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class SetupLoadingScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loading() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            DockDoctorTheme {
                ControllerSetupScreen(
                    SetupFixtures.test().copy(slots = emptyList()),
                    WizardUiState(),
                    SetupFixtures.remap(),
                    SetupFixtures.actions,
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_loading.png")
    }
}
