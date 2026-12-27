package com.odininputmirror.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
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
        capture("setup_browse") {
            ControllerSetupScreen(
                SetupFixtures.test(lit = setOf(SlotIcon.DPAD_LEFT, SlotIcon.B)),
                WizardUiState(),
                SetupFixtures.remap(),
                null,
                SetupFixtures.actions,
            )
        }

    @Test
    fun browseSymmetric() =
        capture("setup_browse_symmetric") {
            ControllerSetupScreen(
                SetupFixtures.test(lit = setOf(SlotIcon.DPAD_UP, SlotIcon.LEFT_STICK_RIGHT)),
                WizardUiState(),
                SetupFixtures.remap(),
                null,
                SetupFixtures.actions,
                layout = PadLayout.SYMMETRIC,
            )
        }

    @Test
    fun change() =
        capture("setup_change") {
            ControllerSetupScreen(
                SetupFixtures.test(),
                WizardUiState(),
                SetupFixtures.remap(picking = GamepadRole.A),
                null,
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
                null,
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
                null,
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
                null,
                SetupFixtures.actions,
            )
        }

    @Test
    fun browseLongTopRow() =
        capture("setup_browse_long_top") {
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
                null,
                SetupFixtures.actions,
            )
        }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        captureRoboImage("src/test/screenshots/$name.png") { DockDoctorTheme { content() } }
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
                    null,
                    SetupFixtures.actions,
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().captureRoboImage("src/test/screenshots/setup_loading.png")
    }
}
