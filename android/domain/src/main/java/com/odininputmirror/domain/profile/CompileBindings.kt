package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingSlot

/**
 * The daemon's binding table for a profile and the user's remaps, on this target's slots.
 *
 * Recomputed on every push and never stored. A binding whose source already is its target is left
 * out wherever the daemon would forward that control the same way unbound, so an identity profile
 * with no remaps compiles to nothing on a pad in the target's layout.
 *
 * The daemon claims a whole axis code once any binding names it, and moves an unbound axis into the
 * target's layout (see [unboundAxisRoute]). So an axis that is remapped in one direction, or that the
 * daemon would move, keeps every half bound, the ones left as they are included.
 *
 * @param read the layout of the node the daemon reads, and [target] the one it writes to. Without
 *   both, no axis is taken to move.
 */
fun compileBindings(
    sources: Map<GamepadRole, ControlRef>,
    slots: List<MappingSlot>,
    remaps: Remaps,
    read: Layout? = null,
    target: Layout? = null,
): ControllerMapping {
    val bindings = mutableListOf<Binding>()
    for ((role, source) in sources) {
        if (role.isStick && source.kind == ControlKind.AXIS && remaps.halves.keys.any { it.role == role }) {
            bindings += halfBindings(role, source, slots, remaps)
            continue
        }
        val wanted = remaps.map[role] ?: RoleTarget(role)
        // A remap onto a role this target lacks lands nowhere; the role keeps its own place instead.
        bindings += landing(source, wanted, slots).ifEmpty { landing(source, RoleTarget(role), slots) }
    }

    fun route(code: Int): Int? =
        if (read == null || target == null) code else unboundAxisRoute(read.axes, target.axes, code)

    val claimed =
        bindings
            .filter { it.source.kind != ControlKind.BUTTON }
            .filter { it.source != it.target || route(it.source.code) != it.source.code }
            .map { it.source.code }
            .toSet()
    val needed = bindings.filter { it.source != it.target || it.source.code in claimed }
    return ControllerMapping(needed + passThroughs(sources.values, claimed, slots, ::route))
}

// The directions of a claimed hat that the profile reads nothing from: bound to where the daemon would
// have sent them, so claiming the other one does not silence them. Only hats: the unread half of a
// trigger's axis is not a control of its own.
private fun passThroughs(
    sources: Collection<ControlRef>,
    claimed: Set<Int>,
    slots: List<MappingSlot>,
    route: (Int) -> Int?,
): List<Binding> =
    claimed.filter { it in HAT_CODES }.flatMap { code ->
        val read = sources.filter { it.kind != ControlKind.BUTTON && it.code == code }
        listOf(-1, 1)
            .filter { direction -> read.none { it.kind == ControlKind.AXIS || it.direction == direction } }
            .mapNotNull { direction ->
                val to = route(code) ?: return@mapNotNull null
                val half = ControlRef.half(to, direction)
                if (slots.none { it.target == half }) return@mapNotNull null
                Binding(ControlRef.half(code, direction), half)
            }
    }

/**
 * The sources an identity profile stands for: every slot's own target. Lets remaps work on a pad
 * that needs no translation, and compiles to nothing on its own.
 */
fun identitySources(slots: List<MappingSlot>): Map<GamepadRole, ControlRef> {
    val sources = mutableMapOf<GamepadRole, ControlRef>()
    for (slot in slots) {
        sources[slot.role] = if (slot.role.isStick) ControlRef.axis(slot.target.code) else slot.target
    }
    return sources
}

private fun landing(
    source: ControlRef,
    wanted: RoleTarget,
    slots: List<MappingSlot>,
): List<Binding> {
    val candidates = slots.filter { it.role == wanted.role }
    if (candidates.isEmpty()) return emptyList()
    if (!wanted.role.isStick) {
        return listOf(Binding(asHalf(source), candidates.first().target))
    }
    if (wanted.direction != 0) {
        val slot = candidates.firstOrNull { it.roleDirection == wanted.direction } ?: return emptyList()
        return listOf(Binding(asHalf(source), slot.target))
    }
    // A whole stick role: a whole source axis splits into its two halves, oriented by the source's
    // direction; anything else drives the positive half, full deflection one way.
    if (source.kind == ControlKind.AXIS) {
        return candidates.map { slot ->
            Binding(ControlRef.half(source.code, source.direction * slot.roleDirection), slot.target)
        }
    }
    val positive = candidates.firstOrNull { it.roleDirection > 0 } ?: return emptyList()
    return listOf(Binding(source, positive.target))
}

/** A stick axis with a direction remapped, one binding per half, a half left as itself included. */
private fun halfBindings(
    role: GamepadRole,
    source: ControlRef,
    slots: List<MappingSlot>,
    remaps: Remaps,
): List<Binding> =
    listOf(-1, 1).flatMap { direction ->
        val own = RoleTarget(role, direction)
        val half = ControlRef.half(source.code, source.direction * direction)
        landing(half, remaps.targetOf(own), slots).ifEmpty { landing(half, own, slots) }
    }

// A whole axis landing on a single slot drives it with the half its orientation points to.
private fun asHalf(source: ControlRef): ControlRef =
    if (source.kind == ControlKind.AXIS) ControlRef.half(source.code, source.direction) else source

private val HAT_CODES = 0x10..0x17
