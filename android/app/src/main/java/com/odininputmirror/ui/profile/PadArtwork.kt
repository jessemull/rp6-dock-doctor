package com.odininputmirror.ui.profile

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.FaceSide
import com.odininputmirror.domain.profile.positionalFaceSides
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where the left stick sits. OFFSET is the Xbox shape (stick top-left, D-pad low and inward), which
 * most pads copy; SYMMETRIC is the PlayStation shape (D-pad top-left, both sticks low).
 */
enum class PadLayout { OFFSET, SYMMETRIC }

/** Where a label stands from the drawing, so its line can meet the side of the part facing it. */
internal enum class Side { LEFT, RIGHT, TOP, BOTTOM }

/** What a shape is to its part: the surface, the outline, or a letter or symbol printed on it. */
private enum class Role { FACE, LINE, MARK }

private class PadPiece(
    val part: String,
    val role: Role,
    val path: Path,
    val fill: Color?,
    val stroke: Color?,
    val width: Float,
)

/** The stretch of the drawing that stands for one control, and where its leader line ends. */
private class Region(
    val icon: SlotIcon,
    val part: String,
    /** Limits lighting to part of a shared shape: one arm of a one-piece D-pad, one side of the bumpers. */
    val clip: Path?,
    val center: Offset,
)

private const val BODY = "BODY"
private const val DPAD = "DPAD"
private const val BUMPERS = "BUMPERS"

/** Parts too large to steer round: lines cross these rather than bend away from them. */
private val OPEN_PARTS = setOf(BODY, BUMPERS, "LEFT_BUMPER", "RIGHT_BUMPER", "LEFT_TRIGGER", "RIGHT_TRIGGER")

/** cos 45°: a point on a part's outline halfway between its side and its top or bottom. */
private const val DIAGONAL = 0.7071f

/** How far into a shared bumper shape each side's bumper reaches. */
private const val BUMPER_SIDE = 0.3f
private const val DPAD_ANCHOR_REACH = 0.3f

/** Triggers and bumpers are slanted, so the side of their box is off the shape: their lines end inside it. */
private val SHOULDER_PARTS = setOf("LEFT_TRIGGER", "RIGHT_TRIGGER", "LEFT_BUMPER", "RIGHT_BUMPER")

/** How far from the middle of a shoulder part toward its side the line ends, as a share of half its width. */
private const val SHOULDER_REACH = 0.45f

/** A trigger narrows toward its tip and its box reaches under the bumper: its line ends near the middle, high. */
private val TRIGGER_PARTS = setOf("LEFT_TRIGGER", "RIGHT_TRIGGER")
private const val TRIGGER_REACH = 0.15f
private const val TRIGGER_DEPTH = 0.4f

/** The same on the side-by-side drawing, whose triggers show less of their face above the bumpers. */
private const val SIDE_BY_SIDE_TRIGGER_DEPTH = 0.3f

/** How far in from each side of the drawing a rear button's line meets its bottom edge. */
private const val REAR_LINE_IN = 0.38f

/** The same on the side-by-side drawing, whose sticks cover that stretch: between the two sticks. */
private const val BETWEEN_STICKS_IN = 0.45f
private const val DIM_ALPHA = 0.35f
private const val HELD_ALPHA = 0.7f
private const val ASKED_ALPHA = 0.4f

private val DPAD_ANGLES =
    mapOf(
        SlotIcon.DPAD_RIGHT to 0f,
        SlotIcon.DPAD_DOWN to 90f,
        SlotIcon.DPAD_LEFT to 180f,
        SlotIcon.DPAD_UP to 270f,
    )

/**
 * A pad drawing from AL2009man's Gamepad Asset Pack (see third-party/gamepad-asset-pack), flattened to
 * one shape per line in a space [width] units wide: `PART ROLE RULE FILL STROKE WIDTH PATHDATA`.
 */
internal class PadDrawing private constructor(
    val width: Float,
    val height: Float,
    private val pieces: List<PadPiece>,
    /** Drawing part for each face button. The imported art names those parts by Xbox position. */
    private val faceParts: Map<SlotIcon, String> = POSITIONAL_FACE_PARTS,
) {
    val aspect: Float get() = width / height

    private val bounds: Map<String, Rect> =
        pieces.groupBy { it.part }.mapValues { (_, list) ->
            list.map { it.path.getBounds() }.reduce { a, b ->
                Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
            }
        }

    private val regions: Map<SlotIcon, Region> =
        SlotIcon.entries.mapNotNull { icon -> regionOf(icon)?.let { icon to it } }.toMap()

    private val regionsByPart: Map<String, List<Region>> = regions.values.groupBy { it.part }

    /** Whether this is the side-by-side drawing, the one with its left stick below the d-pad. */
    private val sideBySide: Boolean
        get() {
            val stick = bounds[SlotIcon.LEFT_STICK_CLICK.name] ?: return false
            val dpad = bounds[DPAD] ?: bounds[SlotIcon.DPAD_UP.name] ?: return false
            return stick.center.y > dpad.center.y
        }

    /** The middle of [icon]'s part, in drawing units. */
    fun anchor(icon: SlotIcon): Offset? = regions[icon]?.center

    /**
     * Where [icon]'s leader line ends, in drawing units: the side of its part facing a label on [side], so
     * the line stops at the part instead of running over it. A wedge of a shared shape keeps its middle.
     *
     * Given where the line starts ([from], in drawing units), a line that would run through another
     * button comes in at the part's lower or upper shoulder instead, if either way is clear.
     */
    fun lineEnd(
        icon: SlotIcon,
        side: Side,
        from: Offset? = null,
    ): Offset? {
        if (icon in BOTTOM_TILES) return bottomEdges[icon]
        val region = regions[icon] ?: return null
        if (region.clip != null) return region.center
        val box = bounds.getValue(region.part)
        if (side == Side.TOP) return Offset(box.center.x, box.top)
        val toward = if (side == Side.LEFT) -1f else 1f
        if (region.part in TRIGGER_PARTS) {
            val depth = if (sideBySide) SIDE_BY_SIDE_TRIGGER_DEPTH else TRIGGER_DEPTH
            return Offset(box.center.x + toward * box.width / 2f * TRIGGER_REACH, box.top + box.height * depth)
        }
        if (region.part in SHOULDER_PARTS) {
            return Offset(box.center.x + toward * box.width / 2f * SHOULDER_REACH, box.center.y)
        }
        val edge = Offset(box.center.x + toward * box.width / 2f, box.center.y)
        if (from == null) return edge
        val across = box.center.x + toward * box.width / 2f * DIAGONAL
        val rise = box.height / 2f * DIAGONAL
        val others = bounds.filterKeys { it != region.part && it !in OPEN_PARTS }.values
        return listOf(edge, Offset(across, box.center.y + rise), Offset(across, box.center.y - rise))
            .firstOrNull { end -> others.none { it.crossedBy(from, end) } } ?: edge
    }

    // Cut out of the body's outline, which is slow, and asked for on every draw of the rear buttons' lines.
    private val bottomEdges: Map<SlotIcon, Offset> by lazy {
        BOTTOM_TILES.mapNotNull { icon -> bottomEdge(icon)?.let { icon to it } }.toMap()
    }

    /**
     * The bottom edge of the body on [icon]'s side of the middle. The rear buttons are behind the pad, so their
     * lines stop at its edge rather than on a part.
     */
    private fun bottomEdge(icon: SlotIcon): Offset? {
        val inset = if (sideBySide) BETWEEN_STICKS_IN else REAR_LINE_IN
        val x = width * if (icon == SlotIcon.M2) inset else 1f - inset
        val strip = Path().apply { addRect(Rect(x - 0.5f, 0f, x + 0.5f, height)) }
        return pieces
            .filter { it.part == BODY }
            .map { Path.combine(PathOperation.Intersect, it.path, strip) }
            .filterNot { it.isEmpty }
            .maxOfOrNull { it.getBounds().bottom }
            ?.let { Offset(x, it) }
    }

    /** A stick's centre and radius, in drawing units, for the arcs that show which way it is pushed. */
    fun stick(click: SlotIcon): Pair<Offset, Float>? =
        bounds[click.name]?.let { it.center to maxOf(it.width, it.height) / 2f }

    /** The same drawing with each face callout pointed at [parts]. */
    fun withFaceParts(parts: Map<SlotIcon, String>): PadDrawing = PadDrawing(width, height, pieces, parts)

    private fun regionOf(icon: SlotIcon): Region? {
        val part = faceParts[icon] ?: icon.name
        bounds[part]?.let { return Region(icon, part, null, it.center) }
        val angle = DPAD_ANGLES[icon]
        val dpad = bounds[DPAD]
        if (angle != null && dpad != null) {
            val reach = maxOf(dpad.width, dpad.height)
            val rad = Math.toRadians(angle.toDouble())
            val toward = Offset(cos(rad).toFloat(), sin(rad).toFloat())
            return Region(
                icon,
                DPAD,
                wedge(dpad.center, angle, reach),
                dpad.center + toward * (reach * DPAD_ANCHOR_REACH),
            )
        }
        val shoulders = bounds[BUMPERS]
        val left = icon == SlotIcon.LEFT_BUMPER
        if (shoulders != null && (left || icon == SlotIcon.RIGHT_BUMPER)) {
            val reach = shoulders.width * BUMPER_SIDE
            val side =
                if (left) {
                    Rect(shoulders.left, shoulders.top, shoulders.left + reach, shoulders.bottom)
                } else {
                    Rect(shoulders.right - reach, shoulders.top, shoulders.right, shoulders.bottom)
                }
            return Region(icon, BUMPERS, Path().apply { addRect(side) }, side.center)
        }
        return null
    }

    /** Draws every shape at [scale] pixels per unit, lighting the controls [lit] and [asked] pick out. */
    fun DrawScope.draw(
        scale: Float,
        accent: Color,
        dimOthers: Boolean,
        lit: (SlotIcon) -> Boolean,
        asked: (SlotIcon) -> Boolean,
        awake: (SlotIcon) -> Boolean,
    ) {
        withTransform({ scale(scale, scale, Offset.Zero) }) {
            pieces.forEach { piece ->
                val own = regionsByPart[piece.part].orEmpty()
                // The body stays; a control stays dim until it is asked for, focused, or set.
                val faded = dimOthers && piece.part != BODY && own.none { awake(it.icon) }
                val alpha = if (faded) DIM_ALPHA else 1f
                drawPiece(
                    piece,
                    piece.fill?.let { it.copy(alpha = it.alpha * alpha) },
                    piece.stroke?.copy(alpha = alpha),
                )
                if (piece.role == Role.MARK) return@forEach
                own.forEach { region ->
                    val held = lit(region.icon)
                    if (!held && !asked(region.icon)) return@forEach
                    val surface = accent.copy(alpha = if (held) HELD_ALPHA else ASKED_ALPHA)
                    val fill = piece.fill?.let { if (piece.role == Role.FACE) surface else accent }
                    val stroke = piece.stroke?.let { accent }
                    val clip = region.clip
                    if (clip ==
                        null
                    ) {
                        drawPiece(piece, fill, stroke)
                    } else {
                        clipPath(clip) { drawPiece(piece, fill, stroke) }
                    }
                }
            }
        }
    }

    companion object {
        fun emptyDrawing(): PadDrawing = PadDrawing(1f, 1f, emptyList())

        fun parse(lines: Sequence<String>): PadDrawing {
            val rows = lines.filter { it.isNotBlank() }.toList()
            if (rows.isEmpty()) return emptyDrawing()
            val (width, height) =
                rows
                    .first()
                    .removePrefix("#")
                    .trim()
                    .split(' ')
                    .map(String::toFloat)
            val pieces =
                rows.drop(1).map { row ->
                    val f = row.split(' ', limit = 7)
                    val path = PathParser().parsePathString(f[6]).toPath()
                    path.fillType = if (f[2] == "e") PathFillType.EvenOdd else PathFillType.NonZero
                    PadPiece(f[0], Role.valueOf(f[1].uppercase()), path, colour(f[3]), colour(f[4]), f[5].toFloat())
                }
            return PadDrawing(width, height, pieces)
        }

        private fun colour(hex: String): Color? = if (hex == "-") null else Color(hex.toLong(16))
    }
}

/** Whether the line from [a] to [b] passes through the oval that fills this box. */
private fun Rect.crossedBy(
    a: Offset,
    b: Offset,
): Boolean {
    fun unit(p: Offset) = Offset((p.x - center.x) / (width / 2f), (p.y - center.y) / (height / 2f))
    val p = unit(a)
    val d = unit(b) - p
    val length = d.getDistanceSquared()
    val t = if (length == 0f) 0f else (-(p.x * d.x + p.y * d.y) / length).coerceIn(0f, 1f)
    return (p + d * t).getDistance() < 1f
}

/** A wedge from [center] reaching [reach] out, a quarter turn wide, centred on [angle] degrees clockwise from 3 o'clock. */
private fun wedge(
    center: Offset,
    angle: Float,
    reach: Float,
): Path {
    fun at(degrees: Float): Offset {
        val rad = Math.toRadians(degrees.toDouble())
        return center + Offset(cos(rad).toFloat(), sin(rad).toFloat()) * reach
    }
    return Path().apply {
        moveTo(center.x, center.y)
        at(angle - 45f).let { lineTo(it.x, it.y) }
        at(angle).let { lineTo(it.x, it.y) }
        at(angle + 45f).let { lineTo(it.x, it.y) }
        close()
    }
}

private fun DrawScope.drawPiece(
    piece: PadPiece,
    fill: Color?,
    stroke: Color?,
) {
    if (fill != null) drawPath(piece.path, fill)
    if (stroke != null && piece.width > 0f) drawPath(piece.path, stroke, style = Stroke(piece.width))
}

/** Each layout's drawing, read once and kept for as long as the app runs. */
private object PadDrawings {
    private val loaded = ConcurrentHashMap<PadLayout, PadDrawing>()

    fun get(
        resources: Resources,
        layout: PadLayout,
    ): PadDrawing =
        loaded.computeIfAbsent(layout) {
            val id = if (layout == PadLayout.SYMMETRIC) R.raw.pad_symmetric else R.raw.pad_offset
            resources.openRawResource(id).bufferedReader().useLines(PadDrawing::parse)
        }
}

/** Reads the drawings in the background, so the setup screen finds them ready. */
@Composable
internal fun PreloadPadDrawings() {
    val resources = LocalResources.current
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { PadLayout.entries.forEach { PadDrawings.get(resources, it) } }
    }
}

/**
 * The drawing for [layout], there from the first frame: the tiles are placed by it, so one that arrived
 * later would make them jump.
 */
@Composable
internal fun rememberPadDrawing(
    layout: PadLayout,
    faceSides: Map<GamepadRole, FaceSide> = emptyMap(),
): PadDrawing {
    val resources = LocalResources.current
    val parts = faceParts(faceSides)
    return remember(layout, parts) { PadDrawings.get(resources, layout).withFaceParts(parts) }
}

/** The art part at each face side. Both drawings name the top button `Y` and the left button `X`. */
internal fun faceParts(sides: Map<GamepadRole, FaceSide>): Map<SlotIcon, String> {
    val placed = sides.ifEmpty { positionalFaceSides() }
    return FACE_ICONS
        .mapNotNull { (role, icon) ->
            val side = placed[role] ?: return@mapNotNull null
            icon to SIDE_PARTS.getValue(side)
        }.toMap()
}

private val FACE_ICONS =
    mapOf(
        GamepadRole.A to SlotIcon.A,
        GamepadRole.B to SlotIcon.B,
        GamepadRole.X to SlotIcon.X,
        GamepadRole.Y to SlotIcon.Y,
    )

private val SIDE_PARTS =
    mapOf(
        FaceSide.TOP to "Y",
        FaceSide.LEFT to "X",
        FaceSide.RIGHT to "B",
        FaceSide.BOTTOM to "A",
    )

private val POSITIONAL_FACE_PARTS = faceParts(positionalFaceSides())

/** The pad with [art]'s held and asked-for parts, filling this canvas's width. */
internal fun DrawScope.drawPadArt(
    drawing: PadDrawing,
    art: PadArt,
    looks: Map<SlotIcon, TileLook>,
    accent: Color,
    focused: SlotIcon? = null,
) {
    val scale = size.width / drawing.width
    val target = art.target
    val targetTile = target?.let(::tileFor)
    val focusedTile = focused?.let(::tileFor)
    with(drawing) {
        draw(
            scale = scale,
            accent = accent,
            dimOthers = art.dim,
            lit = { it in art.lit || looks[it] == TileLook.LIT },
            asked = { it == target || it == targetTile },
            awake = { icon ->
                val tile = tileFor(icon)
                icon == target ||
                    tile == targetTile ||
                    icon == focused ||
                    tile == focusedTile ||
                    looks[tile].let { it != null && it != TileLook.DIM }
            },
        )
    }
    for (click in listOf(SlotIcon.LEFT_STICK_CLICK, SlotIcon.RIGHT_STICK_CLICK)) {
        val (center, radius) = drawing.stick(click) ?: continue
        drawPushes(click, center * scale, radius * scale + 3.dp.toPx(), art, accent)
    }
}

/** A stick push lights the side of the ring it leans toward. */
private fun DrawScope.drawPushes(
    click: SlotIcon,
    center: Offset,
    radius: Float,
    art: PadArt,
    accent: Color,
) {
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
    directions.forEach { (icon, angle) ->
        if (icon in art.lit || icon == art.target) {
            drawArc(
                color = accent,
                startAngle = angle - 40f,
                sweepAngle = 80f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}
