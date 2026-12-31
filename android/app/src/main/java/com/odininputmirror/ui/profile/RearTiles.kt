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

/** Side by side only each column's first and last tiles step in, toward the triggers and M1 and M2. */
private val SIDE_BY_SIDE_INSETS = listOf(48.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 48.dp)

/**
 * How far in from its column each tile stands, top to bottom. The columns are otherwise straight, so
 * the D-pad and the face buttons each read as a group.
 */
internal fun tileInsets(layout: PadLayout): List<Dp> = if (rearInColumns(layout)) SIDE_BY_SIDE_INSETS else emptyList()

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
