package com.odininputmirror.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.ui.theme.dockColors

/** How a tile and its part of the drawing look. */
internal enum class TileLook { IDLE, LIT, TARGET, DONE, DIM }

/** One label beside the drawing: the control ([badge]) and what it does ([text]). */
internal data class CalloutTile(
    val icon: SlotIcon,
    val badge: String,
    val text: String,
    /** [text] says the control acts as something else. */
    val remapped: Boolean = false,
    val look: TileLook = TileLook.IDLE,
)

/** What the drawing shows apart from the tiles: parts held down, the part asked for, and dimming. */
internal data class PadArt(
    val lit: Set<SlotIcon> = emptySet(),
    val target: SlotIcon? = null,
    val dim: Boolean = false,
)

// The order the tiles stand in, top to bottom, matching where each part sits on the pad.
internal val LEFT_TILES =
    listOf(
        SlotIcon.LEFT_TRIGGER,
        SlotIcon.LEFT_BUMPER,
        SlotIcon.VIEW,
        SlotIcon.DPAD_UP,
        SlotIcon.DPAD_LEFT,
        SlotIcon.DPAD_RIGHT,
        SlotIcon.DPAD_DOWN,
        SlotIcon.LEFT_STICK_CLICK,
    )

internal val RIGHT_TILES =
    listOf(
        SlotIcon.RIGHT_TRIGGER,
        SlotIcon.RIGHT_BUMPER,
        SlotIcon.MENU,
        SlotIcon.Y,
        SlotIcon.X,
        SlotIcon.B,
        SlotIcon.A,
        SlotIcon.RIGHT_STICK_CLICK,
    )

/** The tile a slot is shown on: a stick's directions share the tile of its click. */
internal fun tileFor(icon: SlotIcon): SlotIcon =
    when (icon) {
        SlotIcon.LEFT_STICK_UP, SlotIcon.LEFT_STICK_DOWN, SlotIcon.LEFT_STICK_LEFT, SlotIcon.LEFT_STICK_RIGHT ->
            SlotIcon.LEFT_STICK_CLICK
        SlotIcon.RIGHT_STICK_UP, SlotIcon.RIGHT_STICK_DOWN, SlotIcon.RIGHT_STICK_LEFT, SlotIcon.RIGHT_STICK_RIGHT ->
            SlotIcon.RIGHT_STICK_CLICK
        else -> icon
    }

internal fun calloutTileTag(icon: SlotIcon): String = "callout:${icon.name}"

private val TILE_COLUMN_WIDTH = 184.dp
private val COLUMN_GAP = 40.dp
private val MAX_ART_WIDTH = 430.dp
private const val DIM_ALPHA = 0.35f

/**
 * The controller drawing, with a labelled tile for every control in two columns and a line from each
 * tile to its part. The D-pad walks a column up and down and crosses between them; A on a tile opens it
 * and Y resets it.
 *
 * The drawing shows the controls the console receives on a pad of the chosen [layout], whatever the
 * controller in hand looks like; [tiles] lists the ones that can be set.
 */
@Composable
internal fun CalloutPad(
    tiles: List<CalloutTile>,
    art: PadArt,
    modifier: Modifier = Modifier,
    layout: PadLayout = PadLayout.OFFSET,
    /** False while something covers the screen, so focus stays off the tiles underneath. */
    focusable: Boolean = true,
    /** Takes focus when the screen asks for it: on the tile for [anchorIcon], or the first tile. */
    anchor: FocusAnchor? = null,
    anchorIcon: SlotIcon? = null,
    onFocus: (SlotIcon) -> Unit = {},
    onOpen: (SlotIcon) -> Unit = {},
    onReset: (SlotIcon) -> Unit = {},
) {
    val byIcon = tiles.associateBy { it.icon }
    val left = LEFT_TILES.mapNotNull { byIcon[it] }
    val right = RIGHT_TILES.mapNotNull { byIcon[it] }
    val requesters = remember { mutableMapOf<SlotIcon, FocusRequester>() }

    fun requester(icon: SlotIcon) = requesters.getOrPut(icon) { FocusRequester() }
    val anchored = anchorIcon?.takeIf { it in byIcon } ?: (left.firstOrNull() ?: right.firstOrNull())?.icon

    // Window positions, so lines join tiles and parts that live in different layouts.
    val tileEnds = remember { mutableStateMapOf<SlotIcon, Offset>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var artOrigin by remember { mutableStateOf(Offset.Zero) }
    var artScale by remember { mutableStateOf(0f) }

    val line = MaterialTheme.colorScheme.outline
    val lineLit = MaterialTheme.dockColors.focus
    val lookOf = tiles.associate { it.icon to it.look }
    val drawing = rememberPadDrawing(layout)

    BoxWithConstraints(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        val artWidth =
            minOf(maxWidth - TILE_COLUMN_WIDTH * 2 - COLUMN_GAP * 2, maxHeight * drawing.aspect, MAX_ART_WIDTH)
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TileColumn(
                tiles = left,
                alignEnd = true,
                focusable = focusable,
                requester = ::requester,
                across = right.map { requester(it.icon) },
                anchor = anchor,
                anchored = anchored,
                onFocus = onFocus,
                onOpen = onOpen,
                onReset = onReset,
                onEnd = { icon, at -> tileEnds[icon] = at },
            )
            Spacer(Modifier.width(COLUMN_GAP))
            Canvas(
                Modifier
                    .size(artWidth, artWidth / drawing.aspect)
                    .onGloballyPositioned {
                        artOrigin = it.positionInWindow()
                        artScale = it.size.width / drawing.width
                    },
            ) {
                drawPadArt(drawing, art, lookOf, lineLit)
            }
            Spacer(Modifier.width(COLUMN_GAP))
            TileColumn(
                tiles = right,
                alignEnd = false,
                focusable = focusable,
                requester = ::requester,
                across = left.map { requester(it.icon) },
                anchor = anchor,
                anchored = anchored,
                onFocus = onFocus,
                onOpen = onOpen,
                onReset = onReset,
                onEnd = { icon, at -> tileEnds[icon] = at },
            )
        }
        // Over the drawing, so each line reaches its part rather than stopping at the body's edge.
        Canvas(Modifier.matchParentSize()) {
            if (artScale == 0f) return@Canvas
            val stub = 12.dp.toPx()
            tiles.forEach { tile ->
                val end = tileEnds[tile.icon] ?: return@forEach
                val part = drawing.anchor(tile.icon)?.times(artScale) ?: return@forEach
                val from = end - origin
                val to = artOrigin - origin + part
                val strong = tile.look == TileLook.LIT || tile.look == TileLook.TARGET
                val fade = if (tile.look == TileLook.DIM) DIM_ALPHA else 1f
                val colour = (if (strong) lineLit else line).copy(alpha = fade)
                val elbow = Offset(from.x + if (to.x > from.x) stub else -stub, from.y)
                val width = if (strong) 1.5.dp.toPx() else 1.dp.toPx()
                drawLine(colour, from, elbow, strokeWidth = width)
                drawLine(colour, elbow, to, strokeWidth = width)
                drawCircle(colour, radius = 2.dp.toPx(), center = to)
            }
        }
    }
}

@Composable
private fun TileColumn(
    tiles: List<CalloutTile>,
    alignEnd: Boolean,
    focusable: Boolean,
    requester: (SlotIcon) -> FocusRequester,
    across: List<FocusRequester>,
    anchor: FocusAnchor?,
    anchored: SlotIcon?,
    onFocus: (SlotIcon) -> Unit,
    onOpen: (SlotIcon) -> Unit,
    onReset: (SlotIcon) -> Unit,
    onEnd: (SlotIcon, Offset) -> Unit,
) {
    Column(
        modifier = Modifier.width(TILE_COLUMN_WIDTH),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        tiles.forEachIndexed { index, tile ->
            val own = requester(tile.icon)
            // Up from the top falls through to the header's buttons.
            val up = tiles.getOrNull(index - 1)?.let { requester(it.icon) } ?: FocusRequester.Default
            val down = tiles.getOrNull(index + 1)?.let { requester(it.icon) } ?: FocusRequester.Cancel
            val side = across.getOrNull(index.coerceAtMost(across.lastIndex)) ?: FocusRequester.Cancel
            PadTileView(
                tile = tile,
                alignEnd = alignEnd,
                modifier =
                    Modifier
                        .then(if (anchor != null && tile.icon == anchored) Modifier.anchoredBy(anchor) else Modifier)
                        .focusRequester(own)
                        .focusProperties {
                            canFocus = focusable
                            this.up = up
                            this.down = down
                            if (alignEnd) {
                                right = side
                                left = FocusRequester.Cancel
                            } else {
                                left = side
                                right = FocusRequester.Cancel
                            }
                        }.onGloballyPositioned {
                            val at = it.positionInWindow()
                            val x = if (alignEnd) at.x + it.size.width else at.x
                            onEnd(tile.icon, Offset(x, at.y + it.size.height / 2f))
                        },
                onFocus = { onFocus(tile.icon) },
                onOpen = { onOpen(tile.icon) },
                onReset = { onReset(tile.icon) },
            )
        }
    }
}

@Composable
private fun PadTileView(
    tile: CalloutTile,
    alignEnd: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onOpen: () -> Unit,
    onReset: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    val shape = RoundedCornerShape(6.dp)
    val colors = MaterialTheme.dockColors
    val lit = tile.look == TileLook.LIT
    val ringed = focused || tile.look == TileLook.TARGET
    Row(
        modifier =
            modifier
                .testTag(calloutTileTag(tile.icon))
                .alpha(if (tile.look == TileLook.DIM) DIM_ALPHA else 1f)
                .widthIn(max = TILE_COLUMN_WIDTH)
                .height(28.dp)
                .clip(shape)
                .background(
                    when {
                        lit -> MaterialTheme.colorScheme.primary
                        ringed -> colors.focusBg
                        else -> MaterialTheme.colorScheme.surface
                    },
                ).border(
                    width = if (ringed) 2.dp else 1.dp,
                    color =
                        when {
                            ringed -> colors.focus
                            lit -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outline
                        },
                    shape = shape,
                ).onKeyEvent {
                    val reset = it.key == Key.ButtonY && it.type == KeyEventType.KeyDown
                    if (reset) onReset()
                    reset
                }.clickable(interactionSource = interaction, indication = null, onClick = onOpen)
                .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val keyColour = if (lit) colors.highlight.copy(alpha = 0.7f) else colors.textMuted
        val key: @Composable () -> Unit = { TileKey(tile, keyColour) }
        val text: @Composable () -> Unit = {
            Text(
                tile.text,
                color =
                    when {
                        lit -> colors.highlight
                        tile.remapped -> colors.custom
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        if (tile.look == TileLook.DONE && alignEnd) DoneMark()
        if (alignEnd) {
            text()
            key()
        } else {
            key()
            text()
        }
        if (tile.look == TileLook.DONE && !alignEnd) DoneMark()
    }
}

/** The control's own mark, as plain muted characters; the D-pad's are drawn so they sit centred. */
@Composable
private fun TileKey(
    tile: CalloutTile,
    colour: Color,
) {
    val turn =
        when (tile.icon) {
            SlotIcon.DPAD_UP -> 0f
            SlotIcon.DPAD_RIGHT -> 90f
            SlotIcon.DPAD_DOWN -> 180f
            SlotIcon.DPAD_LEFT -> 270f
            else -> null
        }
    if (turn == null) {
        Text(tile.badge, color = colour, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        return
    }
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

@Composable
private fun DoneMark() {
    Text("✓", color = MaterialTheme.dockColors.custom, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}
