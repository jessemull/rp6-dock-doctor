package com.odininputmirror.ui.profile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.FaceSide
import org.junit.Assert.assertEquals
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
    fun triggerAndBumperLinesEndInsideTheirSideOfTheShape() {
        for (drawing in drawings) {
            for ((icon, side) in listOf(SlotIcon.LEFT_TRIGGER to Side.LEFT, SlotIcon.RIGHT_TRIGGER to Side.RIGHT)) {
                val middle = drawing.anchor(icon)!!
                val end = drawing.lineEnd(icon, side)!!
                assertTrue("$icon ends above its middle", end.y < middle.y)
                assertTrue("$icon ends toward its own side", (end.x < middle.x) == (side == Side.LEFT))
            }
        }
    }

    @Test
    fun rearLinesEndLevelOnTheLowerEdgeLeftHandLeft() {
        for (drawing in drawings) {
            val left = drawing.lineEnd(SlotIcon.M2, Side.BOTTOM)!!
            val right = drawing.lineEnd(SlotIcon.M1, Side.BOTTOM)!!
            assertEquals(left.y, right.y, 1f)
            assertTrue(left.x < drawing.width / 2 && right.x > drawing.width / 2)
            assertTrue("below the middle", left.y > drawing.height / 2 && left.y <= drawing.height)
        }
    }

    @Test
    fun bothSticksHaveARingForTheirPushes() {
        for (drawing in drawings) {
            assertNotNull(drawing.stick(SlotIcon.LEFT_STICK_CLICK))
            assertNotNull(drawing.stick(SlotIcon.RIGHT_STICK_CLICK))
        }
    }

    @Test
    fun positionalNamesPointAtTheMatchingSide() {
        for (drawing in drawings) {
            val x = drawing.anchor(SlotIcon.X)!!
            val y = drawing.anchor(SlotIcon.Y)!!
            val a = drawing.anchor(SlotIcon.A)!!
            val b = drawing.anchor(SlotIcon.B)!!
            assertTrue("X should sit above Y", x.y < y.y)
            assertTrue("Y should sit left of B", y.x < b.x)
            assertTrue("A should sit below B", a.y > b.y)
        }
    }

    @Test
    fun nintendoNamesPointAtTheMatchingSide() {
        val sides =
            mapOf(
                GamepadRole.A to FaceSide.RIGHT,
                GamepadRole.B to FaceSide.BOTTOM,
                GamepadRole.X to FaceSide.TOP,
                GamepadRole.Y to FaceSide.LEFT,
            )
        for (drawing in drawings.map { it.withFaceParts(faceParts(sides)) }) {
            val x = drawing.anchor(SlotIcon.X)!!
            val y = drawing.anchor(SlotIcon.Y)!!
            val a = drawing.anchor(SlotIcon.A)!!
            val b = drawing.anchor(SlotIcon.B)!!
            assertTrue("X should sit above A", x.y < a.y)
            assertTrue("Y should sit left of A", y.x < a.x)
            assertTrue("B should sit below A", b.y > a.y)
            assertTrue("B should sit between Y and A", b.x > y.x && b.x < a.x)
            assertTrue("X should sit between Y and A", x.x > y.x && x.x < a.x)
        }
    }
}
