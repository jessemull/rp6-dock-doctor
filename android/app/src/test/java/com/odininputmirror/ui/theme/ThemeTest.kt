package com.odininputmirror.ui.theme

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.odininputmirror.R
import com.odininputmirror.ui.NumberValueRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which palette the app takes, and that light can be read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var scheme: ColorScheme
    private lateinit var dock: DockColors

    private fun read(dark: Boolean? = null) {
        compose.setContent {
            val read =
                @Composable {
                    scheme = MaterialTheme.colorScheme
                    dock = MaterialTheme.dockColors
                }
            if (dark == null) DockDoctorTheme { read() } else DockDoctorTheme(dark) { read() }
        }
        compose.waitForIdle()
    }

    private fun assertContrast(
        least: Float,
        what: String,
        a: Color,
        b: Color,
    ) {
        val (dim, bright) = listOf(a.luminance(), b.luminance()).sorted()
        val ratio = (bright + 0.05f) / (dim + 0.05f)
        assertTrue("$what is $ratio:1, under $least:1", ratio >= least)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun aLightSettingGivesTheLightPalette() {
        read()
        assertEquals(Color(0xFFE4E6EA), scheme.background)
        assertEquals(Color.White, dock.focusGap)
        // The window behind the app, at launch.
        assertEquals(scheme.background.toArgb(), compose.activity.getColor(R.color.window_background))
    }

    @Test
    @Config(qualifiers = "night")
    fun aDarkSettingGivesTheDarkPalette() {
        read()
        assertEquals(Color(0xFF010102), scheme.background)
        assertEquals(Color.Transparent, dock.focusGap)
    }

    @Test
    fun lightTextCanBeReadOnEverySurface() {
        read(dark = false)
        val text =
            mapOf(
                "onSurface" to scheme.onSurface,
                "onSurfaceVariant" to scheme.onSurfaceVariant,
                "error" to scheme.error,
                "textMuted" to dock.textMuted,
                "titleLead" to dock.titleLead,
                "statusGood" to dock.statusGood,
                "dangerLabel" to dock.dangerLabel,
                "fieldCursor" to dock.fieldCursor,
            )
        val surfaces = listOf(scheme.background, scheme.surface, scheme.surfaceVariant, dock.focusBg)
        text.forEach { (name, colour) -> surfaces.forEach { assertContrast(4.5f, name, colour, it) } }
        assertContrast(4.5f, "open tab", scheme.onSurface, dock.railOpen)
        assertContrast(4.5f, "focused tab", scheme.onSurface, dock.railFocusBg)
        assertContrast(4.5f, "onPrimary", scheme.onPrimary, scheme.primary)
        assertContrast(4.5f, "onError", scheme.onError, scheme.error)
    }

    @Test
    fun lightMarksStandOutFromWhatTheyAreDrawnOn() {
        read(dark = false)
        assertContrast(3f, "focused tab ring", dock.railFocus, scheme.background)
        assertContrast(3f, "focus ring and gap", dock.focus, dock.focusGap)
        assertContrast(3f, "focus gap and button", dock.focusGap, scheme.primary)
        assertContrast(3f, "focus gap and Reset", dock.focusGap, scheme.error)
        assertContrast(3f, "disabled toggle", dock.disabledThumbOn, dock.disabledTrackOn)
        assertContrast(3f, "lit arrow", dock.onAccentMark, scheme.primary)
        for (behind in listOf(scheme.surface, scheme.surfaceVariant, dock.focusBg)) {
            assertContrast(3f, "away dot", dock.statusWait, behind)
        }
        assertContrast(1.5f, "away and connected dots", dock.statusWait, dock.statusGood)
        // The face of the pad's buttons, which stays dark.
        for (behind in listOf(scheme.background, Color(0xFF333333))) {
            assertContrast(3f, "padLine", dock.padLine, behind)
            assertContrast(3f, "padAccent", dock.padAccent, behind)
        }
    }

    @Test
    fun aNumberBoxTakesTheNewColoursAndKeepsWhatWasTyped() {
        var dark by mutableStateOf(true)
        compose.setContent {
            DockDoctorTheme(dark) {
                scheme = MaterialTheme.colorScheme
                NumberValueRow("Delay", "", 500, disabled = false, onChange = {}, tag = "on")
            }
        }
        compose.waitForIdle()
        val field =
            compose.activity.window.decorView
                .findField()!!
        val before = scheme.onSurface.toArgb()
        assertEquals(before, field.currentTextColor)
        val selection = field.highlightColor
        compose.runOnUiThread {
            field.isFocusable = true
            field.isFocusableInTouchMode = true
            field.requestFocus()
            field.setText("7")
        }

        dark = false
        compose.waitForIdle()

        assertTrue(before != scheme.onSurface.toArgb())
        assertEquals(scheme.onSurface.toArgb(), field.currentTextColor)
        assertTrue(selection != field.highlightColor)
        assertEquals("7", field.text.toString())
        assertTrue(field.isFocused)
    }

    private fun View.findField(): EditText? =
        when (this) {
            is EditText -> this
            is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findField() }
            else -> null
        }
}
