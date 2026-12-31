package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.BTN_TL2
import com.odininputmirror.domain.model.BTN_TR2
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
 * daemon would move, keeps every half bound, the ones left as they are included. So does an axis a
 * remap drives: the daemon combines only what its table names, and an unnamed stick would overwrite
 * the control remapped onto it.
 *
 * Some pads report a trigger twice, as an axis and as a button. Remapping it moves both
 * (see [triggerTwinBindings]).
 *
 * @param read the layout of the node the daemon reads, and [target] the one it writes to. Without
 *   both, no axis is taken to move.
 * @param guessed roles whose source is only [identitySources]' guess: left out, unless remapped, when
 *   the daemon already sends the source to the same target unbound.
 * @param silenced controls that must send nothing, where unbound they would press a rear button.
 */
fun compileBindings(
    sources: Map<GamepadRole, ControlRef>,
    slots: List<MappingSlot>,
    remaps: Remaps,
    read: Layout? = null,
    target: Layout? = null,
    guessed: Set<GamepadRole> = emptySet(),
    silenced: Set<ControlRef> = emptySet(),
): ControllerMapping {
    val placed = RolePlacement(sources, slots, remaps, read, target, guessed)
    for ((role, source) in sources) placed.place(role, source)

    fun route(code: Int): Int? =
        if (read == null || target == null) code else unboundAxisRoute(read.axes, target.axes, code)

    // A guessed source the daemon moves onto its own target anyway needs no binding.
    fun routedAlready(binding: Binding): Boolean =
        binding in placed.unprofiled &&
            binding.source.kind != ControlKind.BUTTON &&
            binding.source.direction == binding.target.direction &&
            route(binding.source.code) == binding.target.code

    fun drivesRemappedAxis(
        binding: Binding,
        driven: Set<Int>,
    ): Boolean = binding.target.kind != ControlKind.BUTTON && binding.target.code in driven

    val driven =
        placed.remapped
            .filter { it.target.kind != ControlKind.BUTTON }
            .map { it.target.code }
            .toSet()
    val claimed =
        placed.bindings
            .filter { it.source.kind != ControlKind.BUTTON }
            .filter {
                drivesRemappedAxis(it, driven) ||
                    (!routedAlready(it) && (it.source != it.target || route(it.source.code) != it.source.code))
            }.map { it.source.code }
            .toSet()
    val needed =
        placed.bindings.filter { (it.source != it.target && !routedAlready(it)) || it.source.code in claimed }
    val compiled = needed + passThroughs(sources.values, claimed, slots, ::route) + placed.triggerTwins
    val nowhere = target?.nowhere
    val silences = if (nowhere == null) emptyList() else silenced.map { Binding(it, nowhere) }
    val underTwins = axesUnderTwins(placed.triggerTwins, compiled, slots, read, target)
    return ControllerMapping(compiled + underTwins + silences)
}

/** Every source bound to what it acts as, before anything the daemon does by itself is left out. */
private class RolePlacement(
    private val sources: Map<GamepadRole, ControlRef>,
    private val slots: List<MappingSlot>,
    private val remaps: Remaps,
    private val read: Layout?,
    private val target: Layout?,
    private val guessed: Set<GamepadRole>,
) {
    val bindings = mutableListOf<Binding>()

    /** Bound from a source that is only a guess. */
    val unprofiled = mutableSetOf<Binding>()
    val remapped = mutableSetOf<Binding>()
    val triggerTwins = mutableListOf<Binding>()

    fun place(
        role: GamepadRole,
        source: ControlRef,
    ) {
        if (role.isStick && source.kind == ControlKind.AXIS && remaps.halves.keys.any { it.role == role }) {
            val halves = halfBindings(role, source, slots, remaps)
            bindings += halves
            remapped += halves
            return
        }
        val wanted = remaps.map[role] ?: RoleTarget(role)
        // A remap onto a role this target lacks lands nowhere; the role keeps its own place instead.
        val landed = landing(source, wanted, slots).ifEmpty { landing(source, RoleTarget(role), slots) }
        bindings += landed
        if (role in remaps.map) {
            remapped += landed
            triggerTwins += triggerTwinBindings(role, landed, sources, slots, read, target)
        }
        if (role in guessed && role !in remaps.map) unprofiled += landed
    }
}

/**
 * A twin can drive an axis that the pad's own axis also reaches unbound, which would overwrite it.
 * Binds that axis to the trigger it already is, so the daemon combines the two.
 */
private fun axesUnderTwins(
    twins: List<Binding>,
    compiled: List<Binding>,
    slots: List<MappingSlot>,
    read: Layout?,
    target: Layout?,
): List<Binding> {
    if (read == null || target == null) return emptyList()
    return twins.mapNotNull { twin ->
        val slot =
            slots.firstOrNull { it.target == twin.target && it.role in TRIGGER_BUTTONS } ?: return@mapNotNull null
        val own = triggerAxis(slot.role, slots, read, target) ?: return@mapNotNull null
        Binding(own, slot.target).takeIf { compiled.none { isSameControl(it.source, own) } }
    }
}

/**
 * What becomes of a trigger's other report, once the trigger is remapped, on a pad that sends both an
 * axis and a button for it. Left unbound it would go on pressing the trigger the user moved away.
 *
 * Moved onto the other trigger, it follows there. Moved anywhere else it is silenced, not sent along:
 * some pads fire the button at a light touch, which would push an analog control to its limit.
 */
private fun triggerTwinBindings(
    role: GamepadRole,
    landed: List<Binding>,
    sources: Map<GamepadRole, ControlRef>,
    slots: List<MappingSlot>,
    read: Layout?,
    target: Layout?,
): List<Binding> {
    val own = sources[role]
    if (own == null || role !in TRIGGER_BUTTONS || read == null || target == null) return emptyList()
    val landedRole = slots.firstOrNull { slot -> landed.any { it.target == slot.target } }?.role
    if (landedRole == null || landedRole == role) return emptyList()
    val twin =
        (if (own.kind == ControlKind.BUTTON) triggerAxis(role, slots, read, target) else triggerButton(role, own, read))
            ?.takeIf { twin -> sources.values.none { isSameControl(it, twin) } }
            ?: return emptyList()
    val moved =
        if (twin.kind == ControlKind.BUTTON) {
            TRIGGER_BUTTONS[landedRole]?.takeIf { it in target.keys }?.let(ControlRef::button)
        } else {
            slots.firstOrNull { it.role == landedRole && landedRole in TRIGGER_BUTTONS }?.target
        }
    val to = moved ?: target.nowhere
    return listOfNotNull(to?.let { Binding(twin, it) })
}

// The daemon writes nothing for a control bound to an axis its target does not have, which silences it.
private val Layout.nowhere: ControlRef?
    get() = AXIS_CODES.lastOrNull { it !in axes }?.let { ControlRef.half(it, 1) }

// The button beside a trigger read from an axis. With no such axis on the pad, the button is the trigger.
private fun triggerButton(
    role: GamepadRole,
    own: ControlRef,
    read: Layout,
): ControlRef? = TRIGGER_BUTTONS[role]?.takeIf { own.code in read.axes && it in read.keys }?.let(ControlRef::button)

// The axis beside a trigger read from a button: the one the daemon sends to that trigger unbound.
private fun triggerAxis(
    role: GamepadRole,
    slots: List<MappingSlot>,
    read: Layout,
    target: Layout,
): ControlRef? {
    val slot = slots.firstOrNull { it.role == role && it.target.kind != ControlKind.BUTTON }?.target ?: return null
    val code = read.axes.firstOrNull { unboundAxisRoute(read.axes, target.axes, it) == slot.code } ?: return null
    return ControlRef.half(code, slot.direction)
}

private fun isSameControl(
    a: ControlRef,
    b: ControlRef,
): Boolean = a.code == b.code && (a.kind == ControlKind.BUTTON) == (b.kind == ControlKind.BUTTON)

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
 * The sources an identity profile stands for: every slot's own target but Home and Back. Lets remaps
 * work on a pad that needs no translation, and compiles to nothing on its own.
 *
 * With [read] and [target], an axis source is the code on the node the daemon reads that it sends to
 * the slot unbound: a pad with its right stick on RX and RY reaches the target's Z from RX, and its
 * own Z is a trigger. A slot no axis reaches, whose own code the daemon sends elsewhere, is left out.
 */
fun identitySources(
    slots: List<MappingSlot>,
    read: Layout? = null,
    target: Layout? = null,
): Map<GamepadRole, ControlRef> {
    val sources = mutableMapOf<GamepadRole, ControlRef>()
    for (slot in slots.filterNot { it.role.isSystem }) {
        var ref = slot.target
        if (ref.kind != ControlKind.BUTTON && read != null && target != null) {
            val code = unboundSource(read.axes, target.axes, ref.code) ?: continue
            ref = ref.copy(code = code)
        }
        sources[slot.role] = if (slot.role.isStick) ControlRef.axis(ref.code) else ref
    }
    return sources
}

private fun unboundSource(
    read: Set<Int>,
    target: Set<Int>,
    code: Int,
): Int? {
    val own = unboundAxisRoute(read, target, code)
    if (own == code && code in read) return code
    return read.firstOrNull { unboundAxisRoute(read, target, it) == code }
        ?: code.takeIf { own == code }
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

private val AXIS_CODES = 0x00..0x3f

/** The button a pad pairs with each trigger: BTN_TL2 and BTN_TR2. */
private val TRIGGER_BUTTONS = mapOf(GamepadRole.LEFTTRIGGER to BTN_TL2, GamepadRole.RIGHTTRIGGER to BTN_TR2)
