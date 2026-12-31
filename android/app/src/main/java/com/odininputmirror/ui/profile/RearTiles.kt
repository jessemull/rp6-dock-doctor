package com.odininputmirror.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.odininputmirror.domain.model.SlotIcon

/**
 * The rear buttons' tiles, the left hand's first. With the sticks offset they are a row under the
 * columns; side by side, where the sticks stand in the way of its lines, each ends its hand's column.
 */
internal val BOTTOM_TILES = listOf(SlotIcon.M2, SlotIcon.M1)

/** The rear tiles' focus, so what is under the drawing can send up to them. */
internal class RearFocus(
    val m2: FocusRequester = FocusRequester(),
    val m1: FocusRequester = FocusRequester(),
) {
    /** The rear tile's requester, or null for a control that is not on the rear. */
    fun of(icon: SlotIcon): FocusRequester? =
        when (icon) {
            SlotIcon.M2 -> m2
            SlotIcon.M1 -> m1
            else -> null
        }
}

/** Whether M1 and M2 end the columns on [layout] instead of standing in a row under them. */
internal fun rearInColumns(layout: PadLayout): Boolean = layout == PadLayout.SYMMETRIC

/**
 * How far in from its column each tile stands on a handheld with M1 and M2, top to bottom, so the tiles
 * ring the drawing. Offset, the row above and the row below close the ring.
 */
private val OFFSET_RING = listOf(56.dp, 24.dp, 0.dp, 0.dp, 0.dp, 24.dp, 56.dp)

/** Side by side the columns are the whole ring. The last two tiles are narrower or wider than their
 * opposites, so their steps differ to keep the middles level with them. */
private val SIDE_BY_SIDE_RING = listOf(56.dp, 34.dp, 10.dp, (-8).dp, (-14).dp, (-8).dp, 10.dp, 26.dp, 72.dp)

internal fun ringInsets(layout: PadLayout): List<Dp> = if (rearInColumns(layout)) SIDE_BY_SIDE_RING else OFFSET_RING

/** Down from a column goes to its hand's rear tile when that is one of [shown], else [otherwise]. */
internal fun RearFocus?.downFrom(
    column: SlotIcon,
    shown: List<SlotIcon>,
    otherwise: FocusRequester,
): FocusRequester = this?.of(column)?.takeIf { column in shown } ?: otherwise

/** Up from what stands under the drawing goes to [target]; null leaves it to the screen. */
internal fun Modifier.upTo(target: FocusRequester?): Modifier =
    if (target == null) this else focusProperties { up = target }

/** Between the two rear tiles. */
private val BOTTOM_TILES_APART = 104.dp

/** The rear tiles, side by side about the middle, [y] pixels down. */
@Composable
internal fun RearRow(
    tiles: List<CalloutTile>,
    y: Int,
    focusable: Boolean,
    requester: (SlotIcon) -> FocusRequester,
    /** Where up goes from each tile. */
    up: (SlotIcon) -> FocusRequester?,
    below: FocusRequester,
    tileAnchor: TileAnchor,
    actions: TileActions,
    onBox: (SlotIcon, Rect) -> Unit,
) {
    if (tiles.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().offset { IntOffset(0, y) },
        horizontalArrangement = Arrangement.spacedBy(BOTTOM_TILES_APART, Alignment.CenterHorizontally),
    ) {
        tiles.forEachIndexed { index, tile ->
            CalloutTileView(
                tile = tile,
                focusable = focusable,
                own = requester(tile.icon),
                moves =
                    Moves(
                        up = up(tile.icon) ?: FocusRequester.Default,
                        down = below,
                        left = tiles.getOrNull(index - 1)?.let { requester(it.icon) } ?: FocusRequester.Cancel,
                        right = tiles.getOrNull(index + 1)?.let { requester(it.icon) } ?: FocusRequester.Cancel,
                    ),
                anchor = tileAnchor.anchor,
                anchored = tileAnchor.icon,
                actions = actions,
                onBox = { onBox(tile.icon, it) },
            )
        }
    }
}
