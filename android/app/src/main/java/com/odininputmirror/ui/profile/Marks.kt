package com.odininputmirror.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** [text] with its arrows drawn as the D-pad's triangles, so a pressed direction looks like its mark. */
@Composable
internal fun MarkText(
    text: String,
    colour: Color,
    fontSize: TextUnit = 11.5.sp,
) {
    val mark: @Composable (String) -> Unit = {
        Text(it, color = colour, fontSize = fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        var run = ""
        text.forEach { char ->
            val turn = ARROW_TURNS[char]
            if (turn == null) {
                run += char
            } else {
                if (run.isNotEmpty()) mark(run)
                run = ""
                Arrow(turn, colour)
            }
        }
        if (run.isNotEmpty()) mark(run)
    }
}

private val ARROW_TURNS = mapOf('↑' to 0f, '→' to 90f, '↓' to 180f, '←' to 270f)

/** A D-pad triangle pointing [turn] degrees clockwise from up. */
@Composable
internal fun Arrow(
    turn: Float,
    colour: Color,
) {
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(9.dp)) {
            rotate(turn) {
                val tri =
                    Path().apply {
                        moveTo(size.width / 2f, 0f)
                        lineTo(size.width, size.height * 0.8f)
                        lineTo(0f, size.height * 0.8f)
                        close()
                    }
                drawPath(tri, colour)
            }
        }
    }
}

/** A short mapping arrow, pointing right, from the button to the action it sends. */
@Composable
internal fun MapArrow(colour: Color) {
    Canvas(Modifier.size(width = 9.5.dp, height = 8.5.dp)) {
        val stemH = 3.4.dp.toPx() + 2f
        val join = size.width * 0.38f
        val mid = size.height / 2f
        // One outline, so the stem and the head meet with no seam.
        val arrow =
            Path().apply {
                moveTo(0f, mid - stemH / 2f)
                lineTo(join, mid - stemH / 2f)
                lineTo(join, 0f)
                lineTo(size.width, mid)
                lineTo(join, size.height)
                lineTo(join, mid + stemH / 2f)
                lineTo(0f, mid + stemH / 2f)
                close()
            }
        drawPath(arrow, colour)
    }
}

/** A sideways caret, open like a chevron, pointing [turn] degrees clockwise from up. */
@Composable
internal fun Caret(
    turn: Float,
    colour: Color,
) {
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(9.dp)) {
            rotate(turn) {
                val chevron =
                    Path().apply {
                        moveTo(0f, size.height * 0.75f)
                        lineTo(size.width / 2f, size.height * 0.25f)
                        lineTo(size.width, size.height * 0.75f)
                    }
                drawPath(
                    chevron,
                    colour,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
