package com.odininputmirror.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The Retroid Pocket 6 less its status and navigation bars, 55 px each: what the app is given.
@Config(sdk = [35], qualifiers = "w832dp-h420dp-land-369dpi")
class AppRailTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theTabsFitTheRetroidWithoutScrolling() =
        runComposeUiTest {
            setContent { DockDoctorTheme { LeftRail(RailTab.Dock, {}, emptyMap(), {}) } }

            val range =
                onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]

            assertEquals(0f, range.maxValue())
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun everyTabFitsWithItsWholeNameAtTheLargestTextSize() =
        runComposeUiTest {
            var selected by mutableStateOf(RailTab.Dock)
            setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    DockDoctorTheme { LeftRail(selected, {}, emptyMap(), {}) }
                }
            }

            // The open tab's name is bolder, so wider.
            RailTab.entries.forEach { tab ->
                selected = tab
                waitForIdle()
                val range =
                    onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
                assertEquals(0f, range.maxValue())

                val layouts = mutableListOf<TextLayoutResult>()
                onNodeWithText(RuntimeEnvironment.getApplication().getString(tab.label), useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val name = layouts.single()
                val needed = name.multiParagraph.intrinsics.maxIntrinsicWidth
                val room = name.layoutInput.constraints.maxWidth
                assertTrue("$tab needs $needed px and has $room", needed <= room)
            }
        }
}
