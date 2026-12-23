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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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

// The drawing's own units; everything below is placed on this grid and scaled to fit.
private const val ART_W = 480f
private const val ART_H = 260f

private val L_STICK = Offset(200f, 190f)
private val R_STICK = Offset(280f, 190f)
private val DPAD = Offset(120f, 150f)
private val FACE_Y = Offset(360f, 108f)
private val FACE_X = Offset(318f, 150f)
private val FACE_B = Offset(402f, 150f)
private val FACE_A = Offset(360f, 192f)
private const val FACE_R = 15f
private const val STICK_R = 24f
private const val ARM = 42f
private const val ARM_HALF = 14f

/** Where each leader line ends on the drawing. */
private fun partAnchor(icon: SlotIcon): Offset? =
    when (icon) {
        SlotIcon.LEFT_TRIGGER -> Offset(126f, 26f)
        SlotIcon.LEFT_BUMPER -> Offset(96f, 40f)
        SlotIcon.VIEW -> Offset(217f, 118f)
        SlotIcon.DPAD_UP -> Offset(DPAD.x, DPAD.y - ARM + 8f)
        SlotIcon.DPAD_LEFT -> Offset(DPAD.x - ARM + 8f, DPAD.y)
        SlotIcon.DPAD_RIGHT -> Offset(DPAD.x + ARM - 8f, DPAD.y)
        SlotIcon.DPAD_DOWN -> Offset(DPAD.x, DPAD.y + ARM - 8f)
        SlotIcon.LEFT_STICK_CLICK -> L_STICK
        SlotIcon.RIGHT_TRIGGER -> Offset(354f, 26f)
        SlotIcon.RIGHT_BUMPER -> Offset(384f, 40f)
        SlotIcon.MENU -> Offset(263f, 118f)
        SlotIcon.Y -> FACE_Y
        SlotIcon.X -> FACE_X
        SlotIcon.B -> FACE_B
        SlotIcon.A -> FACE_A
        SlotIcon.RIGHT_STICK_CLICK -> R_STICK
        else -> null
    }

/**
 * The controller as an outline, with a labelled tile for every control in two columns and a line from
 * each tile to its part. The D-pad walks a column up and down and crosses between them; A on a tile
 * opens it and Y resets it.
 *
 * [tiles] lists the controls this pad has; parts it lacks are drawn but get no tile.
 */
@Composable
internal fun CalloutPad(
    tiles: List<CalloutTile>,
    art: PadArt,
    modifier: Modifier = Modifier,
    /** False while something covers the screen, so focus stays off the tiles underneath. */
    focusable: Boolean = true,
    /** Where up from a column's top tile goes; nowhere when null. */
    above: FocusRequester? = null,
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

    Box(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        Canvas(Modifier.matchParentSize()) {
            if (artScale == 0f) return@Canvas
            tiles.forEach { tile ->
                val end = tileEnds[tile.icon] ?: return@forEach
                val part = partAnchor(tile.icon) ?: return@forEach
                val from = end - origin
                val to = artOrigin - origin + part * artScale
                val strong = tile.look == TileLook.LIT || tile.look == TileLook.TARGET
                val colour = if (strong) lineLit else line
                val alpha = if (tile.look == TileLook.DIM) DIM_ALPHA else 1f
                val elbow = Offset(from.x + (if (to.x > from.x) 1 else -1) * 10.dp.toPx(), from.y)
                drawLine(colour.copy(alpha = alpha), from, elbow, strokeWidth = 1.dp.toPx())
                drawLine(colour.copy(alpha = alpha), elbow, to, strokeWidth = 1.dp.toPx())
                drawCircle(colour.copy(alpha = alpha), radius = 2.dp.toPx(), center = to)
            }
        }
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            TileColumn(
                tiles = left,
                alignEnd = true,
                focusable = focusable,
                requester = ::requester,
                across = right.map { requester(it.icon) },
                above = above,
                anchor = anchor,
                anchored = anchored,
                onFocus = onFocus,
                onOpen = onOpen,
                onReset = onReset,
                onEnd = { icon, at -> tileEnds[icon] = at },
            )
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val width = minOf(maxWidth, maxHeight * (ART_W / ART_H))
                Canvas(
                    Modifier
                        .size(width, width * (ART_H / ART_W))
                        .onGloballyPositioned {
                            artOrigin = it.positionInWindow()
                            artScale = it.size.width / ART_W
                        },
                ) {
                    drawPad(art, lookOf, PadInk(line = Color(INK), lit = lineLit, fill = PAD_FILL))
                }
            }
            TileColumn(
                tiles = right,
                alignEnd = false,
                focusable = focusable,
                requester = ::requester,
                across = left.map { requester(it.icon) },
                above = above,
                anchor = anchor,
                anchored = anchored,
                onFocus = onFocus,
                onOpen = onOpen,
                onReset = onReset,
                onEnd = { icon, at -> tileEnds[icon] = at },
            )
        }
    }
}

private const val DIM_ALPHA = 0.35f
private const val INK = 0xFFB4B8BF
private val PAD_FILL = Color(0xFF0B0C0D)

private class PadInk(
    val line: Color,
    val lit: Color,
    val fill: Color,
)

@Composable
private fun TileColumn(
    tiles: List<CalloutTile>,
    alignEnd: Boolean,
    focusable: Boolean,
    requester: (SlotIcon) -> FocusRequester,
    across: List<FocusRequester>,
    above: FocusRequester?,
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
            val up = tiles.getOrNull(index - 1)?.let { requester(it.icon) } ?: above ?: FocusRequester.Cancel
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

private val TILE_COLUMN_WIDTH = 196.dp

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
    val background =
        when {
            tile.look == TileLook.LIT -> MaterialTheme.colorScheme.primary
            focused || tile.look == TileLook.TARGET -> colors.focusBg
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
    val border =
        when {
            focused || tile.look == TileLook.TARGET -> colors.focus
            tile.look == TileLook.LIT -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outline
        }
    Row(
        modifier =
            modifier
                .testTag(calloutTileTag(tile.icon))
                .alpha(if (tile.look == TileLook.DIM) DIM_ALPHA else 1f)
                .widthIn(max = TILE_COLUMN_WIDTH)
                .height(32.dp)
                .clip(shape)
                .background(background)
                .border(if (focused || tile.look == TileLook.TARGET) 2.dp else 1.dp, border, shape)
                .onKeyEvent {
                    val reset = it.key == Key.ButtonY && it.type == KeyEventType.KeyDown
                    if (reset) onReset()
                    reset
                }.clickable(interactionSource = interaction, indication = null, onClick = onOpen)
                .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val badge: @Composable () -> Unit = { TileBadge(tile.badge) }
        val text: @Composable () -> Unit = {
            Text(
                tile.text,
                color =
                    when {
                        tile.look == TileLook.LIT -> colors.highlight
                        tile.remapped -> colors.custom
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                fontSize = 13.sp,
                fontWeight = if (tile.remapped) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        if (tile.look == TileLook.DONE && alignEnd) DoneMark()
        if (alignEnd) {
            text()
            badge()
        } else {
            badge()
            text()
        }
        if (tile.look == TileLook.DONE && !alignEnd) DoneMark()
    }
}

@Composable
private fun TileBadge(text: String) {
    Box(
        Modifier
            .widthIn(min = 24.dp)
            .height(20.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.dockColors.borderStrong, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = if (text.length == 1 && !text[0].isLetterOrDigit()) 13.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun DoneMark() {
    Text("✓", color = MaterialTheme.dockColors.custom, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

private fun DrawScope.drawPad(
    art: PadArt,
    looks: Map<SlotIcon, TileLook>,
    ink: PadInk,
) {
    val s = size.width / ART_W
    val stroke = Stroke(width = 1.5.dp.toPx())
    val strong = Stroke(width = 2.5.dp.toPx())

    fun lit(icon: SlotIcon) = icon in art.lit || looks[icon] == TileLook.LIT

    val targetTile = art.target?.let(::tileFor)

    fun alphaOf(icon: SlotIcon?) = if (art.dim && icon != art.target && icon != targetTile) DIM_ALPHA else 1f

    fun part(
        icon: SlotIcon,
        fillShape: DrawScope.(Color) -> Unit,
        outline: DrawScope.(Color, Stroke) -> Unit,
    ) {
        val alpha = alphaOf(icon)
        val target = icon == art.target
        when {
            lit(icon) -> fillShape(ink.lit.copy(alpha = 0.55f * alpha))
            target -> fillShape(ink.lit.copy(alpha = 0.45f))
            else -> fillShape(ink.fill)
        }
        val colour = if (lit(icon) || target) ink.lit else ink.line
        outline(colour.copy(alpha = alpha), if (target) strong else stroke)
    }

    fun rounded(
        icon: SlotIcon,
        rect: Rect,
        radius: Float,
    ) = part(
        icon,
        { drawRoundRect(it, rect.topLeft * s, rect.size * s, CornerRadius(radius * s)) },
        { c, st -> drawRoundRect(c, rect.topLeft * s, rect.size * s, CornerRadius(radius * s), style = st) },
    )

    fun circle(
        icon: SlotIcon,
        center: Offset,
        radius: Float,
    ) = part(
        icon,
        { drawCircle(it, radius * s, center * s) },
        { c, st -> drawCircle(c, radius * s, center * s, style = st) },
    )

    // Shoulders first: the body covers their lower edge.
    rounded(SlotIcon.LEFT_TRIGGER, Rect(96f, 20f, 156f, 40f), 5f)
    rounded(SlotIcon.RIGHT_TRIGGER, Rect(324f, 20f, 384f, 40f), 5f)
    rounded(SlotIcon.LEFT_BUMPER, Rect(64f, 30f, 162f, 52f), 9f)
    rounded(SlotIcon.RIGHT_BUMPER, Rect(318f, 30f, 416f, 52f), 9f)

    val body = bodyPath(s)
    drawPath(body, ink.fill)
    drawPath(body, ink.line.copy(alpha = if (art.dim) DIM_ALPHA else 1f), style = stroke)

    drawDpad(art, s, ink, stroke, ::lit, ::alphaOf)

    circle(SlotIcon.Y, FACE_Y, FACE_R)
    circle(SlotIcon.X, FACE_X, FACE_R)
    circle(SlotIcon.B, FACE_B, FACE_R)
    circle(SlotIcon.A, FACE_A, FACE_R)

    rounded(SlotIcon.VIEW, Rect(200f, 112f, 234f, 124f), 6f)
    rounded(SlotIcon.MENU, Rect(246f, 112f, 280f, 124f), 6f)

    drawStick(art, SlotIcon.LEFT_STICK_CLICK, L_STICK, s, ink, ::part)
    drawStick(art, SlotIcon.RIGHT_STICK_CLICK, R_STICK, s, ink, ::part)
}

private fun bodyPath(s: Float): Path =
    Path().apply {
        moveTo(120f * s, 40f * s)
        lineTo(360f * s, 40f * s)
        arcTo(Rect(255f * s, 40f * s, 465f * s, 250f * s), -90f, 180f, false)
        cubicTo(326f * s, 250f * s, 306f * s, 232f * s, 288f * s, 224f * s)
        lineTo(192f * s, 224f * s)
        cubicTo(174f * s, 232f * s, 154f * s, 250f * s, 120f * s, 250f * s)
        arcTo(Rect(15f * s, 40f * s, 225f * s, 250f * s), 90f, 180f, false)
        close()
    }

private fun DrawScope.drawDpad(
    art: PadArt,
    s: Float,
    ink: PadInk,
    stroke: Stroke,
    lit: (SlotIcon) -> Boolean,
    alphaOf: (SlotIcon?) -> Float,
) {
    val arms =
        listOf(
            SlotIcon.DPAD_UP to Rect(DPAD.x - ARM_HALF, DPAD.y - ARM, DPAD.x + ARM_HALF, DPAD.y - ARM_HALF),
            SlotIcon.DPAD_DOWN to Rect(DPAD.x - ARM_HALF, DPAD.y + ARM_HALF, DPAD.x + ARM_HALF, DPAD.y + ARM),
            SlotIcon.DPAD_LEFT to Rect(DPAD.x - ARM, DPAD.y - ARM_HALF, DPAD.x - ARM_HALF, DPAD.y + ARM_HALF),
            SlotIcon.DPAD_RIGHT to Rect(DPAD.x + ARM_HALF, DPAD.y - ARM_HALF, DPAD.x + ARM, DPAD.y + ARM_HALF),
        )
    val cross =
        Path().apply {
            val l = DPAD.x - ARM
            val r = DPAD.x + ARM
            val t = DPAD.y - ARM
            val b = DPAD.y + ARM
            val il = DPAD.x - ARM_HALF
            val ir = DPAD.x + ARM_HALF
            val iu = DPAD.y - ARM_HALF
            val id = DPAD.y + ARM_HALF
            moveTo(il * s, t * s)
            lineTo(ir * s, t * s)
            lineTo(ir * s, iu * s)
            lineTo(r * s, iu * s)
            lineTo(r * s, id * s)
            lineTo(ir * s, id * s)
            lineTo(ir * s, b * s)
            lineTo(il * s, b * s)
            lineTo(il * s, id * s)
            lineTo(l * s, id * s)
            lineTo(l * s, iu * s)
            lineTo(il * s, iu * s)
            close()
        }
    drawPath(cross, ink.fill)
    arms.forEach { (icon, rect) ->
        val target = icon == art.target
        if (lit(icon) || target) {
            val alpha = if (lit(icon)) 0.55f * alphaOf(icon) else 0.45f
            drawRect(ink.lit.copy(alpha = alpha), rect.topLeft * s, rect.size * s)
        }
    }
    val dpadIcons = arms.map { it.first }
    val active = dpadIcons.any { lit(it) || it == art.target }
    val alpha = if (art.dim && art.target !in dpadIcons) DIM_ALPHA else 1f
    drawPath(cross, (if (active) ink.lit else ink.line).copy(alpha = alpha), style = stroke)
}

private fun DrawScope.drawStick(
    art: PadArt,
    click: SlotIcon,
    center: Offset,
    s: Float,
    ink: PadInk,
    part: (SlotIcon, DrawScope.(Color) -> Unit, DrawScope.(Color, Stroke) -> Unit) -> Unit,
) {
    part(
        click,
        { drawCircle(it, STICK_R * s, center * s) },
        { c, st ->
            drawCircle(c, STICK_R * s, center * s, style = st)
            drawCircle(c, (STICK_R - 9f) * s, center * s, style = Stroke(1.dp.toPx()))
        },
    )
    // A push lights the side of the ring it leans toward.
    val directions =
        if (click == SlotIcon.LEFT_STICK_CLICK) {
            listOf(
                SlotIcon.LEFT_STICK_RIGHT to 0f,
                SlotIcon.LEFT_STICK_DOWN to 90f,
                SlotIcon.LEFT_STICK_LEFT to 180f,
                SlotIcon.LEFT_STICK_UP to 270f,
            )
        } else {
            listOf(
                SlotIcon.RIGHT_STICK_RIGHT to 0f,
                SlotIcon.RIGHT_STICK_DOWN to 90f,
                SlotIcon.RIGHT_STICK_LEFT to 180f,
                SlotIcon.RIGHT_STICK_UP to 270f,
            )
        }
    val radius = (STICK_R + 7f) * s
    directions.forEach { (icon, angle) ->
        if (icon in art.lit || icon == art.target) {
            drawArc(
                color = ink.lit,
                startAngle = angle - 40f,
                sweepAngle = 80f,
                useCenter = false,
                topLeft = Offset(center.x * s - radius, center.y * s - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = 4.dp.toPx()),
            )
        }
    }
}
