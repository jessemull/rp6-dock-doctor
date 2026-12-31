package com.odininputmirror.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.runComposeUiTest
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}
