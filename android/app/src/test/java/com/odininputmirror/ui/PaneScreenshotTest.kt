package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of the main panes, under `src/test/screenshots`. `./gradlew test` only renders
 * them; `recordRoborazziDebug` rewrites the goldens and `verifyRoborazziDebug` compares.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Tall enough that no pane is cut off, so the goldens show every row.
@Config(sdk = [35], qualifiers = "w640dp-h1000dp-port-mdpi")
class PaneScreenshotTest {
    @Test
    fun dockPane() = capture("dock") { DockPanePreview() }

    @Test
    fun gesturesPane() = capture("gestures") { GesturesPanePreview() }

    @Test
    fun extrasPane() = capture("extras") { ExtrasPanePreview() }

    @Test
    fun emulatorsPane() = capture("emulators") { EmulatorsPanePreview() }

    @Test
    fun helpPane() = capture("help") { HelpPanePreview() }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        captureRoboImage("src/test/screenshots/$name.png") { content() }
    }
}
