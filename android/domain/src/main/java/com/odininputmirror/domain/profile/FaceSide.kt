package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.GamepadRole

/** Where a face button sits on the pad, named by position rather than by the letter printed on it. */
enum class FaceSide { TOP, RIGHT, BOTTOM, LEFT }

/**
 * Where each named face button sits on this pad.
 *
 * The database names positions the Xbox way: `a` is the bottom button, `b` the right, `x` the left
 * and `y` the top. The letter a button is called by is the name of the code it sends, which is what
 * the setup screen and Press to Map already show. Empty when the database cannot place all four.
 */
fun faceButtonSides(
    mapping: SdlMapping,
    layout: Layout,
): Map<GamepadRole, FaceSide> = faceLink(mapping, layout).sides

/**
 * How the setup screen names face buttons, and which profile role each of those buttons fills.
 *
 * Empty when the database cannot place all four. An empty link leaves every role as it is, which is
 * also right for a pad whose codes already match the names on the screen.
 */
fun faceLink(
    mapping: SdlMapping,
    layout: Layout,
): FaceLink {
    val resolved = mapping.resolve(layout)
    val sides = mutableMapOf<GamepadRole, FaceSide>()
    val profileOf = mutableMapOf<GamepadRole, GamepadRole>()
    for ((role, side) in SDL_FACE_SIDES) {
        val code = resolved[role]?.takeIf { it.kind == ControlKind.BUTTON }?.code ?: return FaceLink.NONE
        val letter = letterOf(code) ?: return FaceLink.NONE
        if (sides.put(letter, side) != null || profileOf.put(letter, role) != null) return FaceLink.NONE
    }
    return if (sides.size == SDL_FACE_SIDES.size) FaceLink(sides, profileOf) else FaceLink.NONE
}

/** The face button a code is called on the setup screen, or null when the code is not a face button. */
fun faceScreenRole(code: Int): GamepadRole? = letterOf(code)

/**
 * Face buttons as the setup screen names them.
 *
 * [profileOf] maps the name on the screen to the profile role that button fills. Remaps stay in
 * profile roles; the screen converts at the edge so a press of B is saved and shown as B.
 */
data class FaceLink(
    val sides: Map<GamepadRole, FaceSide> = emptyMap(),
    val profileOf: Map<GamepadRole, GamepadRole> = emptyMap(),
) {
    /** The profile role [screen] fills. Unchanged when this pad needs no conversion. */
    fun profileRole(screen: GamepadRole): GamepadRole = profileOf[screen] ?: screen

    /** The screen name of profile role [profile]. */
    fun screenOf(profile: GamepadRole): GamepadRole =
        profileOf.entries.firstOrNull { it.value == profile }?.key ?: profile

    fun screenOf(target: RoleTarget): RoleTarget = target.copy(role = screenOf(target.role))

    fun profileOf(target: RoleTarget): RoleTarget = target.copy(role = profileRole(target.role))

    /** [remaps] as the setup screen shows them: face keys and targets named by the button pressed. */
    fun screenRemaps(remaps: Remaps): Remaps {
        if (profileOf.isEmpty()) return remaps
        return remaps.converted { screenOf(it) }
    }

    /** Screen remaps written back as the profile roles the daemon applies. */
    fun profileRemaps(remaps: Remaps): Remaps {
        if (profileOf.isEmpty()) return remaps
        return remaps.converted { profileRole(it) }
    }

    /** A captured profile, keyed by screen names, written back under the profile roles. */
    fun profileMapping(mapping: SdlMapping): SdlMapping {
        if (profileOf.isEmpty()) return mapping
        return SdlMapping(mapping.entries.mapKeys { profileRole(it.key) })
    }

    /** A profile keyed by its roles, shown under the screen names of the buttons that fill them. */
    fun screenMapping(mapping: SdlMapping): SdlMapping {
        if (profileOf.isEmpty()) return mapping
        return SdlMapping(mapping.entries.mapKeys { screenOf(it.key) })
    }

    companion object {
        val NONE = FaceLink()
    }
}

private fun Remaps.converted(rename: (GamepadRole) -> GamepadRole): Remaps =
    Remaps(
        map = map.entries.associate { (role, target) -> rename(role) to target.copy(role = rename(target.role)) },
        halves = halves,
    )

/** Positions used when the database cannot place the pad: each code sits where its Linux name says. */
fun positionalFaceSides(): Map<GamepadRole, FaceSide> =
    mapOf(
        GamepadRole.A to FaceSide.BOTTOM,
        GamepadRole.B to FaceSide.RIGHT,
        GamepadRole.X to FaceSide.TOP,
        GamepadRole.Y to FaceSide.LEFT,
    )

private val SDL_FACE_SIDES =
    mapOf(
        GamepadRole.Y to FaceSide.TOP,
        GamepadRole.B to FaceSide.RIGHT,
        GamepadRole.A to FaceSide.BOTTOM,
        GamepadRole.X to FaceSide.LEFT,
    )

private fun letterOf(code: Int): GamepadRole? =
    when (code) {
        BTN_SOUTH -> GamepadRole.A
        BTN_EAST -> GamepadRole.B
        BTN_NORTH -> GamepadRole.X
        BTN_WEST -> GamepadRole.Y
        else -> null
    }

private const val BTN_SOUTH = 0x130
private const val BTN_EAST = 0x131
private const val BTN_NORTH = 0x133
private const val BTN_WEST = 0x134
