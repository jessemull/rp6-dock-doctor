package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingSlot

/** One evdev event: what the controller reported, or what the daemon would write for it. */
data class PadEvent(
    val type: Int,
    val code: Int,
    val value: Int,
)

/** An axis's travel, as the kernel reports it. */
data class AxisRange(
    val minimum: Int,
    val maximum: Int,
    val rest: Int,
)

/**
 * What the daemon would write for each event the controller sends, worked out in the app: the same
 * rules as `mapping_apply` in `mapping.c`, applied to a binding table.
 *
 * Compiled with no remaps, the table gives the controller's own meaning, which is what the setup
 * screen navigates by so that a remap being edited can never take away the controls that undo it.
 *
 * Axis ranges are optional. Without one an axis passes through unscaled, as the daemon does, and an
 * axis that only drives a half or a button reads as untouched; hats always have their -1 to 1 range.
 */
class BindingSimulator(
    mapping: ControllerMapping,
    private val sourceAxes: Set<Int>,
    private val targetAxes: Set<Int>,
    sourceRanges: Map<Int, AxisRange> = emptyMap(),
    targetRanges: Map<Int, AxisRange> = emptyMap(),
) {
    private val bindings: List<Binding> = mapping.bindings
    private val sourceRange = withHats(sourceRanges, sourceAxes)
    private val targetRange = withHats(targetRanges, targetAxes)
    private val drive = FloatArray(bindings.size)
    private val pressed = BooleanArray(bindings.size)

    /** The events the daemon would write for [event], in order. */
    fun apply(event: PadEvent): List<PadEvent> {
        if (event.type != EV_KEY && event.type != EV_ABS) return listOf(event)
        val matched = bindings.indices.filter { matches(bindings[it], event) }
        if (matched.isEmpty()) return listOfNotNull(forwardUnbound(event))
        return matched.mapNotNull { applyBinding(it, event) }
    }

    private fun matches(
        binding: Binding,
        event: PadEvent,
    ): Boolean =
        if (binding.source.kind == ControlKind.BUTTON) {
            event.type == EV_KEY && binding.source.code == event.code
        } else {
            event.type == EV_ABS && binding.source.code == event.code
        }

    private fun applyBinding(
        index: Int,
        event: PadEvent,
    ): PadEvent? {
        val binding = bindings[index]
        val source = binding.source
        val target = binding.target
        if (source.kind == ControlKind.BUTTON && target.kind == ControlKind.BUTTON) {
            return event.copy(code = target.code)
        }
        if (source.kind == ControlKind.AXIS && target.kind == ControlKind.AXIS) {
            val flip = direction(source.direction) * direction(target.direction) < 0
            return event.copy(code = target.code, value = scale(source.code, target.code, event.value, flip))
        }
        val driven = sourceDrive(binding, event)
        if (target.kind == ControlKind.BUTTON) {
            val held = if (pressed[index]) driven > PRESS_LEAVE else driven >= PRESS_ENTER
            if (held == pressed[index]) return null
            pressed[index] = held
            return PadEvent(EV_KEY, target.code, if (held) 1 else 0)
        }
        val range = targetRange[target.code] ?: return null
        drive[index] = driven
        return PadEvent(EV_ABS, target.code, combinedAxisValue(target.code, range))
    }

    private fun sourceDrive(
        binding: Binding,
        event: PadEvent,
    ): Float {
        if (binding.source.kind == ControlKind.BUTTON) return if (event.value != 0) 1f else 0f
        val range = sourceRange[binding.source.code] ?: return 0f
        val dir = direction(binding.source.direction)
        val available = if (dir > 0) range.maximum.toLong() - range.rest else range.rest.toLong() - range.minimum
        if (available <= 0) return 0f
        val travelled = (event.value.toLong() - range.rest) * dir
        return when {
            travelled <= 0 -> 0f
            travelled >= available -> 1f
            else -> (travelled.toDouble() / available).toFloat()
        }
    }

    private fun combinedAxisValue(
        code: Int,
        range: AxisRange,
    ): Int {
        var positive = 0f
        var negative = 0f
        bindings.forEachIndexed { i, binding ->
            val target = binding.target
            if (target.kind == ControlKind.BUTTON || target.code != code) return@forEachIndexed
            if (binding.source.kind == ControlKind.AXIS && target.kind == ControlKind.AXIS) return@forEachIndexed
            if (target.direction < 0) negative = maxOf(negative, drive[i]) else positive = maxOf(positive, drive[i])
        }
        val net = positive - negative
        return if (net >= 0f) {
            range.rest + (net * (range.maximum - range.rest) + 0.5f).toInt()
        } else {
            range.rest - (-net * (range.rest - range.minimum) + 0.5f).toInt()
        }
    }

    private fun forwardUnbound(event: PadEvent): PadEvent? {
        if (event.type != EV_ABS) return event
        val code = unboundAxisRoute(event.code) ?: return null
        return event.copy(code = code, value = scale(event.code, code, event.value, flip = false))
    }

    // The kernel's gamepad axes and plain HID's disagree about what Z and RZ are; see mapping.c.
    private fun unboundAxisRoute(code: Int): Int? {
        val from = layoutOf(sourceAxes)
        val to = layoutOf(targetAxes)
        val routed =
            when {
                from == AxisLayout.KERNEL && to == AxisLayout.HID -> KERNEL_TO_HID[code] ?: code
                from == AxisLayout.HID && to == AxisLayout.KERNEL -> HID_TO_KERNEL[code] ?: code
                else -> code
            }
        return if (routed != code && routed !in targetAxes) null else routed
    }

    private fun scale(
        fromCode: Int,
        toCode: Int,
        value: Int,
        flip: Boolean,
    ): Int {
        val from = sourceRange[fromCode] ?: return value
        val to = targetRange[toCode] ?: return value
        val sourceSpan = from.maximum.toLong() - from.minimum
        val targetSpan = to.maximum.toLong() - to.minimum
        if (sourceSpan <= 0 || targetSpan <= 0) return value
        var travelled = (value.toLong() - from.minimum).coerceIn(0, sourceSpan)
        if (flip) travelled = sourceSpan - travelled
        return (to.minimum + travelled * targetSpan / sourceSpan).toInt()
    }

    private enum class AxisLayout { OTHER, KERNEL, HID }

    private fun layoutOf(axes: Set<Int>): AxisLayout =
        when {
            ABS_RX in axes && ABS_RY in axes -> AxisLayout.KERNEL
            ABS_Z in axes && ABS_RZ in axes -> AxisLayout.HID
            else -> AxisLayout.OTHER
        }

    private companion object {
        const val EV_KEY = 0x01
        const val EV_ABS = 0x03
        const val ABS_Z = 0x02
        const val ABS_RX = 0x03
        const val ABS_RY = 0x04
        const val ABS_RZ = 0x05
        const val ABS_GAS = 0x09
        const val ABS_BRAKE = 0x0a
        const val PRESS_ENTER = 0.55f
        const val PRESS_LEAVE = 0.45f
        val HATS = 0x10..0x17
        val HAT_RANGE = AxisRange(-1, 1, 0)

        val KERNEL_TO_HID = mapOf(ABS_RX to ABS_Z, ABS_RY to ABS_RZ, ABS_Z to ABS_BRAKE, ABS_RZ to ABS_GAS)
        val HID_TO_KERNEL = mapOf(ABS_Z to ABS_RX, ABS_RZ to ABS_RY, ABS_BRAKE to ABS_Z, ABS_GAS to ABS_RZ)

        fun direction(value: Int) = if (value < 0) -1 else 1

        fun withHats(
            ranges: Map<Int, AxisRange>,
            axes: Set<Int>,
        ): Map<Int, AxisRange> = axes.filter { it in HATS }.associateWith { HAT_RANGE } + ranges
    }
}

/** A role going down or coming back up on the target, as the console would see it. */
data class RoleChange(
    val role: GamepadRole,
    /** For a stick role, which way; 0 for everything else. */
    val direction: Int,
    val down: Boolean,
)

/**
 * Turns what the target receives back into roles, through its [slots]: a button by its code, and a
 * D-pad hat or stick half by which way the axis moved past half its travel.
 */
class TargetRoles(
    private val slots: List<MappingSlot>,
    targetRanges: Map<Int, AxisRange> = emptyMap(),
) {
    private val ranges = targetRanges
    private val held = mutableSetOf<MappingSlot>()

    fun changes(event: PadEvent): List<RoleChange> =
        when (event.type) {
            0x01 -> buttonChanges(event)
            0x03 -> axisChanges(event)
            else -> emptyList()
        }

    private fun buttonChanges(event: PadEvent): List<RoleChange> {
        // Autorepeat (2) is neither a press nor a release.
        if (event.value == 2) return emptyList()
        return slots
            .filter { it.target.kind == ControlKind.BUTTON && it.target.code == event.code }
            .mapNotNull { change(it, event.value != 0) }
    }

    private fun axisChanges(event: PadEvent): List<RoleChange> {
        val range = ranges[event.code] ?: if (event.code in 0x10..0x17) AxisRange(-1, 1, 0) else null
        return slots
            .filter { it.target.kind != ControlKind.BUTTON && it.target.code == event.code }
            .mapNotNull { slot ->
                val dir = if (slot.target.direction < 0) -1 else 1
                val travelled = (event.value - (range?.rest ?: 0)) * dir
                val available = range?.let { if (dir > 0) it.maximum - it.rest else it.rest - it.minimum } ?: 1
                change(slot, available > 0 && travelled * 2 >= available)
            }
    }

    private fun change(
        slot: MappingSlot,
        down: Boolean,
    ): RoleChange? {
        val was = slot in held
        if (was == down) return null
        if (down) held += slot else held -= slot
        return RoleChange(slot.role, slot.roleDirection, down)
    }
}

/** A controller's binding table and the two layouts it runs between, with the target's [slots]. */
data class ControllerMeaning(
    val mapping: ControllerMapping,
    val sourceAxes: Set<Int>,
    val targetAxes: Set<Int>,
    val slots: List<MappingSlot>,
) {
    fun simulator(sourceRanges: Map<Int, AxisRange> = emptyMap()) =
        BindingSimulator(mapping, sourceAxes, targetAxes, sourceRanges)

    fun roles() = TargetRoles(slots)

    /** What the button with evdev [code] is on this controller as it plays: the role it presses, if any. */
    fun roleOfButton(code: Int): GamepadRole? = roleTargetOfButton(code)?.role

    /** The role and stick half a button currently is, for saving a remap. */
    fun roleTargetOfButton(code: Int): RoleTarget? {
        val roles = roles()
        val played =
            simulator()
                .apply(PadEvent(EV_KEY_TYPE, code, 1))
                .flatMap { roles.changes(it) }
                .firstOrNull { it.down }
        if (played != null) return RoleTarget(played.role, played.direction)
        // Target d-pad slots are the hat when there is one, so a pad that also reports BTN_DPAD_*
        // would otherwise look like nothing. The same for trigger keys on a pad whose slots are axes.
        return when (code) {
            0x220 -> RoleTarget(GamepadRole.DPUP)
            0x221 -> RoleTarget(GamepadRole.DPDOWN)
            0x222 -> RoleTarget(GamepadRole.DPLEFT)
            0x223 -> RoleTarget(GamepadRole.DPRIGHT)
            0x138 -> RoleTarget(GamepadRole.LEFTTRIGGER)
            0x139 -> RoleTarget(GamepadRole.RIGHTTRIGGER)
            else -> null
        }
    }

    /**
     * What an axis half is on this controller as it plays: a d-pad direction, a trigger, or a stick
     * tilt. Hats use their -1 to 1 range; other axes are pushed to a full-scale value.
     */
    fun roleOfAxis(
        code: Int,
        sign: Int,
    ): GamepadRole? = roleTargetOfAxis(code, sign)?.role

    /** The role and stick half an axis currently is, for saving a remap. */
    fun roleTargetOfAxis(
        code: Int,
        sign: Int,
    ): RoleTarget? {
        val value = if (code in HAT_CODES) sign else sign * AXIS_FULL
        val roles = roles()
        // A half-axis binding reads as untouched without a range. Test lighting asks at full
        // deflection, so a missing range is treated as that travel.
        val ranges =
            (sourceAxes + targetAxes).associateWith { axis ->
                if (axis in HAT_CODES) AxisRange(-1, 1, 0) else AxisRange(-AXIS_FULL, AXIS_FULL, 0)
            }
        val played =
            BindingSimulator(mapping, sourceAxes, targetAxes, ranges, ranges)
                .apply(PadEvent(EV_ABS_TYPE, code, value))
                .flatMap { roles.changes(it) }
                .firstOrNull { it.down }
                ?: return null
        return RoleTarget(played.role, played.direction)
    }

    private companion object {
        const val EV_KEY_TYPE = 0x01
        const val EV_ABS_TYPE = 0x03
        const val AXIS_FULL = 32767
        val HAT_CODES = 0x10..0x17
    }
}
