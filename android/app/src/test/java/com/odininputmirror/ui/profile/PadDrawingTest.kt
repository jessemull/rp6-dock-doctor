package com.odininputmirror.ui.profile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.odininputmirror.R
import com.odininputmirror.domain.model.SlotIcon
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Both bundled drawings parse and have a part for every control the screen labels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PadDrawingTest {
    private val drawings =
        listOf(R.raw.pad_offset, R.raw.pad_symmetric).map { id ->
            ApplicationProvider
                .getApplicationContext<Context>()
                .resources
                .openRawResource(id)
                .bufferedReader()
                .useLines(PadDrawing::parse)
        }

    @Test
    fun everyLabelledControlPointsInsideBothDrawings() {
        for (drawing in drawings) {
            for (icon in LEFT_TILES + RIGHT_TILES) {
                val at = drawing.anchor(icon)
                assertNotNull("$icon has no part", at)
                assertTrue("$icon lies outside", at!!.x in 0f..drawing.width && at.y in 0f..drawing.height)
            }
        }
    }

    @Test
    fun bothSticksHaveARingForTheirPushes() {
        for (drawing in drawings) {
            assertNotNull(drawing.stick(SlotIcon.LEFT_STICK_CLICK))
            assertNotNull(drawing.stick(SlotIcon.RIGHT_STICK_CLICK))
        }
    }
}
