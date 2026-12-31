package com.odininputmirror.ui.profile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.odininputmirror.domain.model.SlotIcon

private const val DIM_ALPHA = 0.35f

/** The drawing as laid out: its top left corner, and pixels per drawing unit. */
internal class ArtPlace(
    val drawing: PadDrawing,
    val at: Offset,
    val scale: Float,
)

internal class LineColours(
    val idle: Color,
    val lit: Color,
)

/** A line from each of [tiles] to its part. [boxOf] is where a tile stands. */
internal fun DrawScope.drawLeaders(
    tiles: List<CalloutTile>,
    sides: Map<SlotIcon, Side>,
    art: ArtPlace,
    /** The left of the two tiles above the drawing, whose line leaves its right end. */
    topLeft: CalloutTile?,
    colours: LineColours,
    focused: SlotIcon?,
    boxOf: (SlotIcon) -> Rect?,
) {
    val stub = 12.dp.toPx()
    tiles.forEach { tile ->
        val side = sides[tile.icon] ?: return@forEach
        val box = boxOf(tile.icon) ?: return@forEach
        // Each line leaves its tile's inner end and bends after a short level stub.
        val fromRight = side == Side.LEFT || (side == Side.TOP && tile == topLeft) || tile.icon == SlotIcon.M2
        val start = Offset(if (fromRight) box.right else box.left, box.center.y)
        val elbow = start + Offset(if (fromRight) stub else -stub, 0f)
        val part = art.drawing.lineEnd(tile.icon, side, (elbow - art.at) / art.scale) ?: return@forEach
        val to = art.at + part * art.scale
        val strong = tile.look == TileLook.LIT || tile.look == TileLook.TARGET
        val fade = if (tile.look == TileLook.DIM && tile.icon != focused) DIM_ALPHA else 1f
        val colour = (if (strong) colours.lit else colours.idle).copy(alpha = fade)
        val width = if (strong) 1.5.dp.toPx() else 1.dp.toPx()
        drawLine(colour, start, elbow, strokeWidth = width)
        drawLine(colour, elbow, to, strokeWidth = width)
        // A rear button is not at the end of its line, so no dot says it is.
        if (tile.icon !in BOTTOM_TILES) drawCircle(colour, radius = 2.dp.toPx(), center = to)
    }
}
