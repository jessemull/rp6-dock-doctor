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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.FaceSide
import com.odininputmirror.ui.focusGap
import com.odininputmirror.ui.theme.dockColors
import kotlin.math.abs

/** How a tile and its part of the drawing look. */
internal enum class TileLook { IDLE, LIT, TARGET, DIM }

/** A tile's [TileLook], which is only drawn, published so a test can read it. */
internal val TileLookKey = SemanticsPropertyKey<TileLook>("TileLook")

/** One label beside the drawing: the control ([badge]) and what it does ([text]). */
internal data class CalloutTile(
    val icon: SlotIcon,
    val badge: String,
    val text: String,
    /** [text] says the control acts as something else. */
    val remapped: Boolean = false,
    val look: TileLook = TileLook.IDLE,
    /** The tile stands for the whole stick, not only its press, and carries a stick's mark. */
    val stick: Boolean = false,
    /** Press to Map: this control is set, so its border is green. */
    val set: Boolean = false,
    /** What a screen reader says: the control, and what it does when that is something else. */
    val spoken: String = text,
)

/** What the drawing shows apart from the tiles: parts held down, the part asked for, and dimming. */
internal data class PadArt(
    val lit: Set<SlotIcon> = emptySet(),
    val target: SlotIcon? = null,
    val dim: Boolean = false,
    /** Where each face button sits on the loaded pad. Empty uses the positional fallback. */
    val faceSides: Map<GamepadRole, FaceSide> = emptyMap(),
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

/**
 * Tiles that stand above the drawing on a layout, left then right, lines dropping straight down. On the
 * offset pad View and Menu sit between the left stick and the face buttons, where a line from either
 * column would cross a part.
 */
internal fun topTiles(layout: PadLayout): List<SlotIcon> =
    if (layout == PadLayout.OFFSET) listOf(SlotIcon.VIEW, SlotIcon.MENU) else emptyList()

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

private val TILE_COLUMN_WIDTH = 212.dp
private val COLUMN_GAP = 40.dp
private val TILE_GAP = 8.dp
private val TILE_HEIGHT = 28.dp

/** Between the tiles above the drawing, so each sits toward its own column. */
private val TOP_TILES_APART = 160.dp
private val MAX_ART_WIDTH = 430.dp
private const val DIM_ALPHA = 0.35f

/**
 * The controller drawing, with a labelled tile for every control in two columns and a line from each
 * tile to its part. The D-pad walks a column up and down and crosses between them; A on a tile opens it
 * and Y resets it.
 *
 * With [rear], M1 and M2 stand under the columns or end them ([rearInColumns]), and room is kept for
 * them whether or not [tiles] lists them, so the drawing is the same size and place for every
 * controller.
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
    /** The rear tiles' focus on a handheld that has M1 and M2, else null. */
    rear: RearFocus? = null,
    /** Where down goes from the bottom tile of either column, or from the rear tiles. */
    below: FocusRequester = FocusRequester.Cancel,
    onTile: TileActions = TileActions(),
    /** The stick tile whose parts menu is open, and the menu drawn on it. */
    stickMenu: OpenStickMenu? = null,
    /** The controller drawn: another one starts with no control singled out. */
    player: Int = 1,
) {
    val drawing = rememberPadDrawing(layout, art.faceSides)
    // Invisible stand-ins for a pad with no tiles yet, so the drawing stays put until the labels arrive.
    val geometry =
        tiles.ifEmpty {
            (LEFT_TILES + RIGHT_TILES).distinct().map { CalloutTile(icon = it, badge = "", text = "") }
        }
    // In the columns, stand-ins hold M1 and M2's places while there are no tiles for them.
    val columnRear = if (rear != null && rearInColumns(layout)) BOTTOM_TILES else emptyList()
    val byIcon = (columnRear.map { CalloutTile(icon = it, badge = "", text = "") } + geometry).associateBy { it.icon }
    val shown = tiles.associateBy { it.icon }
    var focusedIcon by remember(player) { mutableStateOf<SlotIcon?>(null) }
    val actions =
        TileActions(
            onFocus = { icon ->
                focusedIcon = icon
                onTile.onFocus(icon)
            },
            onOpen = onTile.onOpen,
            onReset = onTile.onReset,
        )
    val topIcons = topTiles(layout)
    val top = topIcons.mapNotNull { byIcon[it] }

    // Top to bottom by where each line meets the drawing, so no two lines cross; at the same height the
    // part nearer the column comes first.
    fun column(
        icons: List<SlotIcon>,
        side: Side,
    ) = icons
        .filter { it !in topIcons }
        .mapNotNull { byIcon[it] }
        .sortedWith(
            compareBy<CalloutTile> { it.icon in BOTTOM_TILES }
                .thenBy { drawing.lineEnd(it.icon, side)?.y ?: 0f }
                .thenBy { (drawing.lineEnd(it.icon, side)?.x ?: 0f) * if (side == Side.LEFT) 1f else -1f },
        )
    val left = column(LEFT_TILES + columnRear.filter { it == SlotIcon.M2 }, Side.LEFT)
    val right = column(RIGHT_TILES + columnRear.filter { it == SlotIcon.M1 }, Side.RIGHT)
    val sides =
        BOTTOM_TILES.associateWith { Side.BOTTOM } +
            left.associate { it.icon to Side.LEFT } +
            right.associate { it.icon to Side.RIGHT } +
            top.associate { it.icon to Side.TOP }
    val requesters = remember { mutableMapOf<SlotIcon, FocusRequester>() }

    fun requester(icon: SlotIcon) = rear?.of(icon) ?: requesters.getOrPut(icon) { FocusRequester() }
    val rearRow = rear != null && columnRear.isEmpty()
    val bottom = BOTTOM_TILES.filter { rearRow && it in shown }
    val anchored = anchorIcon?.takeIf { it in byIcon } ?: (left.firstOrNull() ?: right.firstOrNull())?.icon

    // Window positions, so lines join tiles and parts that live in different layouts.
    val tileBoxes = remember { mutableStateMapOf<SlotIcon, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var artOrigin by remember { mutableStateOf(Offset.Zero) }
    var artScale by remember { mutableStateOf(0f) }

    val line = MaterialTheme.dockColors.padLine
    val lineLit = MaterialTheme.dockColors.padAccent
    val lookOf = tiles.associate { it.icon to it.look }
    val density = LocalDensity.current

    BoxWithConstraints(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        // Room under the drawing for the rear row, and as much above, so the drawing stays centred.
        val rearRoom = if (rearRow) TILE_HEIGHT + TILE_GAP else 0.dp
        val artWidth =
            minOf(
                maxWidth - TILE_COLUMN_WIDTH * 2 - COLUMN_GAP * 2,
                (maxHeight - rearRoom * 2) * drawing.aspect,
                MAX_ART_WIDTH,
            )
        val artHeight = artWidth / drawing.aspect
        // The height, in pixels from the top, that each tile would like its middle at: level with its part.
        val artTop = with(density) { ((maxHeight - artHeight) / 2).toPx() }
        val artBottom = artTop + with(density) { artHeight.toPx() }
        val unit = with(density) { artWidth.toPx() } / drawing.width

        val tileHeight = with(density) { TILE_HEIGHT.roundToPx() }
        val gap = with(density) { TILE_GAP.roundToPx() }

        fun tops(column: List<CalloutTile>) =
            settle(
                wants = column.map { artTop + (drawing.lineEnd(it.icon, sides.getValue(it.icon))?.y ?: 0f) * unit },
                height = tileHeight,
                gap = gap,
                space = constraints.maxHeight,
            )
        // Everything moves together so the drawing and its tiles sit in the middle, top to bottom.
        // Both columns start level, the higher one moving down, so the triggers' tiles face each other.
        val leftSettled = tops(left)
        val rightSettled = tops(right)
        val level = maxOf(leftSettled.firstOrNull() ?: 0, rightSettled.firstOrNull() ?: 0)
        // One tile gap above both columns, like the tiles below it, so a long top tile can never meet a trigger's.
        val rowTop = level - gap - tileHeight
        val leftLevel = leftSettled.map { it + level - leftSettled.first() }
        val rightLevel = rightSettled.map { it + level - rightSettled.first() }
        val placed = leftLevel + rightLevel
        val highest = (placed + listOfNotNull(artTop.toInt(), rowTop.takeIf { top.isNotEmpty() })).min()
        // One tile gap under both columns, as the top row stands one above them.
        val columnsFoot = maxOf(artBottom.toInt(), (placed.maxOrNull() ?: 0) + tileHeight)
        val rearTop = columnsFoot + gap
        val lowest = if (rearRow) rearTop + tileHeight else columnsFoot
        val shift = maxOf((constraints.maxHeight - (lowest - highest)) / 2, 0) - highest
        val leftTops = leftLevel.map { it + shift }
        val rightTops = rightLevel.map { it + shift }

        // Each tile's step in from its column, in pixels, counted over the whole column so that a tile
        // left out does not move the others.
        val insets = if (rear == null) emptyList() else with(density) { tileInsets(layout).map { it.roundToPx() } }

        // Across to the tile on the other side nearest in height, with tiles level with their parts.
        fun across(
            from: List<Int>,
            to: List<CalloutTile>,
            toTops: List<Int>,
        ) = from
            .map { top -> to.getOrNull(toTops.indices.minByOrNull { abs(toTops[it] - top) } ?: -1) }
            .map { it?.let { tile -> requester(tile.icon) } ?: FocusRequester.Cancel }

        fun requesterOf(tile: CalloutTile?) = tile?.let { requester(it.icon) }
        val topLeft = top.getOrNull(0)
        val topRight = top.getOrNull(1)
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TileColumn(
                tiles = left.mapNotNull { shown[it.icon] },
                places = placesOf(left, leftTops, insets, shown.keys),
                alignEnd = true,
                focusable = focusable,
                requester = ::requester,
                above = requesterOf(topLeft) ?: FocusRequester.Default,
                below = rear.downFrom(SlotIcon.M2, bottom, below),
                across = across(leftTops, right, rightTops),
                tileAnchor = TileAnchor(anchor, anchored),
                actions = actions,
                onBox = { icon, box -> tileBoxes[icon] = box },
                stickMenu = stickMenu,
            )
            Spacer(Modifier.width(COLUMN_GAP))
            Canvas(
                Modifier
                    .offset { IntOffset(0, shift) }
                    .size(artWidth, artHeight)
                    .onGloballyPositioned {
                        artOrigin = it.positionInWindow()
                        artScale = it.size.width / drawing.width
                    },
            ) {
                drawPadArt(drawing, art, lookOf, lineLit, focusedIcon)
            }
            Spacer(Modifier.width(COLUMN_GAP))
            TileColumn(
                tiles = right.mapNotNull { shown[it.icon] },
                places = placesOf(right, rightTops, insets, shown.keys),
                alignEnd = false,
                focusable = focusable,
                requester = ::requester,
                above = requesterOf(topRight) ?: requesterOf(topLeft) ?: FocusRequester.Default,
                below = rear.downFrom(SlotIcon.M1, bottom, below),
                across = across(rightTops, left, leftTops),
                tileAnchor = TileAnchor(anchor, anchored),
                actions = actions,
                onBox = { icon, box -> tileBoxes[icon] = box },
                stickMenu = stickMenu,
            )
        }
        // Side by side about the middle, above the drawing; up goes on to the header's buttons.
        val topShown = top.mapNotNull { shown[it.icon] }
        if (topShown.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().offset { IntOffset(0, rowTop + shift) }) {
                topShown.forEachIndexed { index, tile ->
                    val first = index == 0
                    if (!first) Spacer(Modifier.width(TOP_TILES_APART))
                    Box(
                        Modifier.weight(1f),
                        contentAlignment = if (first) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        CalloutTileView(
                            tile = tile,
                            maxWidth = Dp.Unspecified,
                            focusable = focusable,
                            own = requester(tile.icon),
                            moves =
                                Moves(
                                    up = FocusRequester.Default,
                                    down =
                                        requesterOf(
                                            (if (first) left else right).firstOrNull(),
                                        ) ?: FocusRequester.Cancel,
                                    left = requesterOf(topLeft.takeIf { !first }) ?: FocusRequester.Cancel,
                                    right = requesterOf(topRight.takeIf { first }) ?: FocusRequester.Cancel,
                                ),
                            anchor = anchor,
                            anchored = anchored,
                            actions = actions,
                            onBox = { tileBoxes[tile.icon] = it },
                            stickMenu = stickMenu,
                        )
                    }
                }
            }
        }
        RearRow(
            tiles = bottom.map(shown::getValue),
            y = minOf(rearTop + shift, constraints.maxHeight - tileHeight),
            focusable = focusable,
            requester = ::requester,
            up = { requesterOf(mapOf(SlotIcon.M2 to left, SlotIcon.M1 to right)[it]?.lastOrNull()) },
            below = below,
            tileAnchor = TileAnchor(anchor, anchored),
            actions = actions,
            onBox = { icon, box -> tileBoxes[icon] = box },
        )
        // Over the drawing, so each line reaches its part rather than stopping at the body's edge.
        Canvas(Modifier.matchParentSize()) {
            if (artScale == 0f) return@Canvas
            val art = ArtPlace(drawing, artOrigin - origin, artScale)
            drawLeaders(tiles, sides, art, topLeft, LineColours(line, lineLit), focusedIcon) {
                tileBoxes[it]?.translate(-origin)
            }
        }
    }
}

/**
 * Where [column]'s tiles that are [shown] go. [insets] is counted over the whole column, so that a tile
 * left out does not move the others.
 */
private fun placesOf(
    column: List<CalloutTile>,
    tops: List<Int>,
    insets: List<Int>,
    shown: Set<SlotIcon>,
): List<IntOffset> =
    column.indices
        .filter { column[it].icon in shown }
        .map { IntOffset(insets.getOrElse(it) { 0 }, tops[it]) }

/** The stick tile whose parts menu is open, and the menu drawn on that tile. */
internal class OpenStickMenu(
    val icon: SlotIcon,
    val menu: @Composable () -> Unit,
)

/** What a tile reports: taking focus, A to open it, and Y to reset it. */
internal class TileActions(
    val onFocus: (SlotIcon) -> Unit = {},
    val onOpen: (SlotIcon) -> Unit = {},
    val onReset: (SlotIcon) -> Unit = {},
)

/** Focus the screen asked for, and the tile that should take it. */
internal class TileAnchor(
    val anchor: FocusAnchor?,
    val icon: SlotIcon?,
)

/** Where the D-pad goes from a tile. */
internal class Moves(
    val up: FocusRequester,
    val down: FocusRequester,
    val left: FocusRequester,
    val right: FocusRequester,
)

@Composable
private fun TileColumn(
    tiles: List<CalloutTile>,
    /** Each tile's step in toward the drawing and its top, in pixels from the column's top. */
    places: List<IntOffset>,
    alignEnd: Boolean,
    focusable: Boolean,
    requester: (SlotIcon) -> FocusRequester,
    /** Where up goes from the top tile: a tile above the drawing, or the header's buttons. */
    above: FocusRequester,
    /** Where down goes from the bottom tile. */
    below: FocusRequester,
    across: List<FocusRequester>,
    tileAnchor: TileAnchor,
    actions: TileActions,
    onBox: (SlotIcon, Rect) -> Unit,
    stickMenu: OpenStickMenu?,
) {
    Layout(
        modifier = Modifier.width(TILE_COLUMN_WIDTH).fillMaxHeight(),
        content = {
            tiles.forEachIndexed { index, tile ->
                val side = across.getOrNull(index) ?: FocusRequester.Cancel
                CalloutTileView(
                    tile = tile,
                    focusable = focusable,
                    own = requester(tile.icon),
                    moves =
                        Moves(
                            up = tiles.getOrNull(index - 1)?.let { requester(it.icon) } ?: above,
                            down = tiles.getOrNull(index + 1)?.let { requester(it.icon) } ?: below,
                            left = if (alignEnd) FocusRequester.Cancel else side,
                            right = if (alignEnd) side else FocusRequester.Cancel,
                        ),
                    anchor = tileAnchor.anchor,
                    anchored = tileAnchor.icon,
                    actions = actions,
                    onBox = { onBox(tile.icon, it) },
                    stickMenu = stickMenu,
                )
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p ->
                val at = places.getOrElse(i) { IntOffset.Zero }
                p.place(if (alignEnd) constraints.maxWidth - p.width + at.x else -at.x, at.y)
            }
        }
    }
}

@Composable
internal fun CalloutTileView(
    tile: CalloutTile,
    // A column's width keeps tiles in their column; the top row has room for whole labels.
    maxWidth: Dp = TILE_COLUMN_WIDTH,
    focusable: Boolean,
    own: FocusRequester,
    moves: Moves,
    anchor: FocusAnchor?,
    anchored: SlotIcon?,
    actions: TileActions,
    onBox: (Rect) -> Unit,
    stickMenu: OpenStickMenu? = null,
) {
    Box {
        PadTileView(
            tile = tile,
            maxWidth = maxWidth,
            modifier =
                Modifier
                    .then(if (anchor != null && tile.icon == anchored) Modifier.anchoredBy(anchor) else Modifier)
                    .focusRequester(own)
                    .focusProperties {
                        canFocus = focusable
                        up = moves.up
                        down = moves.down
                        left = moves.left
                        right = moves.right
                    }.onGloballyPositioned { onBox(it.boundsInWindow()) },
            onFocus = { actions.onFocus(tile.icon) },
            onOpen = { actions.onOpen(tile.icon) },
            onReset = { actions.onReset(tile.icon) },
        )
        val openMenu = stickMenu
        if (tile.stick && openMenu != null && tile.icon == openMenu.icon) openMenu.menu()
    }
}

/**
 * Tops for tiles [height] tall that would like their middles at [wants], top to bottom, at least [gap]
 * apart and inside [space]. Tiles that crowd each other stand as a block centred on what they want, so a
 * crowd spreads both ways from its parts rather than only downward.
 */
private fun settle(
    wants: List<Float>,
    height: Int,
    gap: Int,
    space: Int,
): List<Int> {
    val step = height + gap

    // The top a block's first tile is best at: the average of what each of its tiles would give it.
    fun best(
        first: Int,
        count: Int,
    ) = (0 until count).map { wants[first + it] - height / 2f - it * step }.average().toFloat()

    // Blocks of tiles packed a step apart, each as (first tile, tile count, first tile's top).
    val blocks = ArrayDeque<Triple<Int, Int, Float>>()
    for (i in wants.indices) {
        var block = Triple(i, 1, best(i, 1))
        while (blocks.isNotEmpty() && blocks.last().let { it.third + it.second * step > block.third }) {
            val before = blocks.removeLast()
            val count = before.second + block.second
            block = Triple(before.first, count, best(before.first, count))
        }
        blocks.addLast(block)
    }
    val tops = IntArray(wants.size)
    blocks.forEach { (at, size, top) -> for (k in 0 until size) tops[at + k] = (top + k * step).toInt() }
    for (i in tops.indices) tops[i] = maxOf(tops[i], if (i == 0) 0 else tops[i - 1] + step)
    for (i in tops.indices.reversed()) {
        tops[i] =
            minOf(tops[i], if (i == tops.lastIndex) space - height else tops[i + 1] - step)
    }
    for (i in tops.indices) tops[i] = maxOf(tops[i], if (i == 0) 0 else tops[i - 1] + step)
    return tops.toList()
}

@Composable
private fun PadTileView(
    tile: CalloutTile,
    maxWidth: Dp,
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
                .semantics {
                    this[TileLookKey] = tile.look
                    // The stand-ins for a pad still loading have nothing to say.
                    if (tile.spoken.isNotEmpty()) contentDescription = tile.spoken
                }.alpha(if (tile.look == TileLook.DIM && !focused) DIM_ALPHA else 1f)
                .widthIn(max = maxWidth)
                .height(TILE_HEIGHT)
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
                            tile.remapped || tile.set -> colors.statusGood
                            else -> MaterialTheme.colorScheme.outline
                        },
                    shape = shape,
                ).focusGap(ringed && lit, ring = 2.dp, shape)
                .onKeyEvent {
                    val reset = it.key == Key.ButtonY && it.type == KeyEventType.KeyDown
                    if (reset) onReset()
                    reset
                }.clickable(interactionSource = interaction, indication = null, onClick = onOpen)
                .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Secondary grey, lifted only a little so the short mark stays readable.
        val markColour =
            lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.onSurface, 0.12f)
        val keyColour = if (lit) MaterialTheme.colorScheme.onPrimary else markColour
        val key: @Composable () -> Unit = {
            TileKey(tile, keyColour)
        }
        val text: @Composable () -> Unit = {
            Text(
                tile.text,
                color =
                    when {
                        lit -> MaterialTheme.colorScheme.onPrimary
                        tile.remapped -> colors.statusGood
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        // Both sides read the same way: the button, then the action it sends. A changed action is green.
        key()
        MapArrow(if (lit) colors.onAccentMark else markColour)
        text()
    }
}

/** The control's own mark, as the short button label; the D-pad's and a whole stick's are drawn. */
@Composable
private fun TileKey(
    tile: CalloutTile,
    colour: Color,
) {
    if (tile.stick) StickMark(colour) else KeyMark(tile.icon, tile.badge, colour)
}

/** A thumbstick seen from above: a ring with its cap in the middle. */
@Composable
private fun StickMark(colour: Color) {
    Canvas(Modifier.size(12.dp)) {
        val stroke = 1.4.dp.toPx()
        drawCircle(colour, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
        drawCircle(colour, radius = size.minDimension * 0.22f)
    }
}

/**
 * [icon]'s mark: [badge] as the short button label, or for a direction an arrow drawn so it sits centred, after
 * L or R for a stick's.
 */
@Composable
internal fun KeyMark(
    icon: SlotIcon,
    badge: String,
    colour: Color,
) {
    val turn =
        when (icon) {
            SlotIcon.DPAD_UP, SlotIcon.LEFT_STICK_UP, SlotIcon.RIGHT_STICK_UP -> 0f
            SlotIcon.DPAD_RIGHT, SlotIcon.LEFT_STICK_RIGHT, SlotIcon.RIGHT_STICK_RIGHT -> 90f
            SlotIcon.DPAD_DOWN, SlotIcon.LEFT_STICK_DOWN, SlotIcon.RIGHT_STICK_DOWN -> 180f
            SlotIcon.DPAD_LEFT, SlotIcon.LEFT_STICK_LEFT, SlotIcon.RIGHT_STICK_LEFT -> 270f
            else -> null
        }
    if (turn == null) {
        Text(badge, color = colour, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        return
    }
    val stick =
        when (icon.role) {
            GamepadRole.LEFTX, GamepadRole.LEFTY -> "L"
            GamepadRole.RIGHTX, GamepadRole.RIGHTY -> "R"
            else -> null
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (stick != null) {
            Text(stick, color = colour, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Arrow(turn, colour)
    }
}
