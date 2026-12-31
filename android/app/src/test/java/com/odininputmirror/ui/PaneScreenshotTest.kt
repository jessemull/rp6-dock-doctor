package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.roborazziSystemPropertyTaskType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of the main panes in dark and light, under `src/test/screenshots`. `./gradlew test` composes each pane
 * without capturing it; `recordRoborazziDebug` rewrites the goldens and `verifyRoborazziDebug`
 * compares.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Tall enough that no pane is cut off, so the goldens show every row.
@Config(sdk = [35], qualifiers = "w640dp-h1000dp-port-night-mdpi")
class PaneScreenshotTest {
    @Test
    fun dockPane() = capture("dock") { DockPanePreview() }

    @Test
    fun dockPaneWithFourPlayers() = capture("dock-players") { DockPanePlayersPreview() }

    @Test
    fun gesturesPane() = capture("gestures") { GesturesPanePreview() }

    @Test
    fun extrasPane() = capture("extras") { ExtrasPanePreview() }

    @Test
    fun emulatorsPane() = capture("emulators") { EmulatorsPanePreview() }

    @Test
    fun helpPane() = capture("help") { HelpPanePreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun dockPaneInLight() = capture("dock_light") { DockPanePreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun dockPaneWithFourPlayersInLight() = capture("dock-players_light") { DockPanePlayersPreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun gesturesPaneInLight() = capture("gestures_light") { GesturesPanePreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun extrasPaneInLight() = capture("extras_light") { ExtrasPanePreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun emulatorsPaneInLight() = capture("emulators_light") { EmulatorsPanePreview() }

    @Test
    @Config(qualifiers = "+notnight")
    fun helpPaneInLight() = capture("help_light") { HelpPanePreview() }

    @OptIn(ExperimentalTestApi::class)
    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        // Capture does nothing unless a Roborazzi task asked for it, so compose here as well.
        if (roborazziSystemPropertyTaskType().isEnabled()) {
            captureRoboImage("src/test/screenshots/$name.png") { content() }
        } else {
            runComposeUiTest {
                setContent { content() }
                onRoot().assertExists()
            }
        }
    }
}
