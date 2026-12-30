package com.odininputmirror.ui.profile

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.odininputmirror.R
import com.odininputmirror.domain.model.SlotIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the drawing lights, read back from the pixels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PadArtworkDrawingTest {
    private val drawings =
        listOf(R.raw.pad_offset, R.raw.pad_symmetric).map { id ->
            ApplicationProvider
                .getApplicationContext<Context>()
                .resources
                .openRawResource(id)
                .bufferedReader()
                .useLines(PadDrawing::parse)
        }

    /** Where the accent colour landed, in drawing units. */
    private fun accented(
        drawing: PadDrawing,
        art: PadArt,
        looks: Map<SlotIcon, TileLook> = emptyMap(),
    ): List<Offset> {
        val scale = WIDTH / drawing.width
        val height = (drawing.height * scale).toInt() + 1
        val bitmap = ImageBitmap(WIDTH, height)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(bitmap),
            Size(WIDTH.toFloat(), height.toFloat()),
        ) {
            drawPadArt(drawing, art, looks, ACCENT)
        }
        val pixels = bitmap.toPixelMap()
        return buildList {
            for (x in 0 until WIDTH) {
                for (y in 0 until height) {
                    val p = pixels[x, y]
                    if (p.alpha > 0.3f && p.red > 0.8f && p.blue > 0.8f && p.green < 0.2f) {
                        add(Offset(x / scale, y / scale))
                    }
                }
            }
        }
    }

    private fun List<Offset>.middle() = Offset(map { it.x }.average().toFloat(), map { it.y }.average().toFloat())

    @Test
    fun nothingIsLitUntilAControlIsHeldOrAskedFor() {
        drawings.forEach { assertEquals(0, accented(it, PadArt(dim = true)).size) }
    }

    @Test
    fun aHeldOrAskedForButtonIsLitWhereItSits() {
        drawings.forEach { drawing ->
            val at = drawing.anchor(SlotIcon.A)!!
            listOf(
                accented(drawing, PadArt(lit = setOf(SlotIcon.A))),
                accented(drawing, PadArt(target = SlotIcon.A, dim = true)),
                accented(drawing, PadArt(), mapOf(SlotIcon.A to TileLook.LIT)),
            ).forEach { pixels ->
                assertTrue(pixels.isNotEmpty())
                assertTrue((pixels.middle() - at).getDistance() < drawing.width * 0.05f)
            }
        }
    }

    @Test
    fun eachDpadDirectionLightsItsOwnSide() {
        drawings.forEach { drawing ->
            val up = accented(drawing, PadArt(lit = setOf(SlotIcon.DPAD_UP))).middle()
            val down = accented(drawing, PadArt(lit = setOf(SlotIcon.DPAD_DOWN))).middle()
            val left = accented(drawing, PadArt(lit = setOf(SlotIcon.DPAD_LEFT))).middle()
            val right = accented(drawing, PadArt(lit = setOf(SlotIcon.DPAD_RIGHT))).middle()

            assertTrue(up.y < down.y)
            assertTrue(left.x < right.x)
        }
    }

    @Test
    fun eachBumperLightsItsOwnSide() {
        drawings.forEach { drawing ->
            val left = accented(drawing, PadArt(lit = setOf(SlotIcon.LEFT_BUMPER))).middle()
            val right = accented(drawing, PadArt(lit = setOf(SlotIcon.RIGHT_BUMPER))).middle()

            assertTrue(left.x < drawing.width / 2)
            assertTrue(right.x > drawing.width / 2)
        }
    }

    @Test
    fun aStickPushLightsTheSideItLeansTo() {
        drawings.forEach { drawing ->
            listOf(
                Triple(SlotIcon.LEFT_STICK_CLICK, SlotIcon.LEFT_STICK_UP, SlotIcon.LEFT_STICK_DOWN),
                Triple(SlotIcon.RIGHT_STICK_CLICK, SlotIcon.RIGHT_STICK_UP, SlotIcon.RIGHT_STICK_DOWN),
            ).forEach { (click, up, down) ->
                val middle = drawing.stick(click)!!.first
                val pushedUp = accented(drawing, PadArt(lit = setOf(up)))
                val pushedDown = accented(drawing, PadArt(target = down))

                assertTrue(pushedUp.minOf { it.y } < middle.y - drawing.stick(click)!!.second * 0.9f)
                assertTrue(pushedDown.maxOf { it.y } > middle.y + drawing.stick(click)!!.second * 0.9f)
            }
        }
    }

    @Test
    fun aLeaderLineEndsOnTheSideFacingItsLabel() {
        drawings.forEach { drawing ->
            val middle = drawing.anchor(SlotIcon.A)!!
            val edge = drawing.lineEnd(SlotIcon.A, Side.RIGHT)!!

            assertTrue(drawing.lineEnd(SlotIcon.A, Side.LEFT)!!.x < middle.x)
            assertTrue(drawing.lineEnd(SlotIcon.A, Side.RIGHT)!!.x > middle.x)
            assertTrue(drawing.lineEnd(SlotIcon.A, Side.TOP)!!.y < middle.y)
            // A clear run keeps the side. One that would cross B comes in at the lower shoulder.
            assertEquals(edge, drawing.lineEnd(SlotIcon.A, Side.RIGHT, Offset(drawing.width, middle.y)))
            val reach = edge.x - middle.x
            val pastB = drawing.anchor(SlotIcon.B)!! + Offset(6f, -3.3f) * reach
            val shoulder = drawing.lineEnd(SlotIcon.A, Side.RIGHT, pastB)!!
            val rise = middle.y - drawing.lineEnd(SlotIcon.A, Side.TOP)!!.y
            assertEquals(middle.x + reach * COS_45, shoulder.x, 0.5f)
            assertEquals(middle.y + rise * COS_45, shoulder.y, 0.5f)
        }
    }

    private companion object {
        const val WIDTH = 600
        const val COS_45 = 0.7071f
        val ACCENT = Color(0xFFFF00FF)
    }
}
