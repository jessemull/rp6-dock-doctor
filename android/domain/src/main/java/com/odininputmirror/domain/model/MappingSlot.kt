package com.odininputmirror.domain.model

/**
 * One slot the user can point a control at: what the target should be told, and what to call it.
 *
 * The editor lists every slot, and the guided mapping walks them in pad order (`wizardSteps`). A slot
 * with no binding is still not "unfinished": that control is forwarded exactly as the pad reports it,
 * which is the right answer for most slots on most pads.
 */
data class MappingSlot(
    val label: String,
    val target: ControlRef,
    /** Which control this is on the pad, for the list to draw. */
    val icon: SlotIcon,
) {
    /** The standard role this slot is where the target receives. */
    val role: GamepadRole get() = icon.role

    /** For a stick slot, which half of its role's axis it is: 1 or -1. 0 for every other slot. */
    val roleDirection: Int get() = icon.roleDirection
}

/**
 * Which control a slot stands for.
 *
 * Named rather than carrying artwork or a character: what the control *is* belongs here, and how it
 * is drawn belongs to whatever is drawing it.
 */
enum class SlotIcon(
    val role: GamepadRole,
    val roleDirection: Int = 0,
) {
    A(GamepadRole.A),
    B(GamepadRole.B),
    X(GamepadRole.X),
    Y(GamepadRole.Y),
    LEFT_BUMPER(GamepadRole.LEFTSHOULDER),
    RIGHT_BUMPER(GamepadRole.RIGHTSHOULDER),
    LEFT_TRIGGER(GamepadRole.LEFTTRIGGER),
    RIGHT_TRIGGER(GamepadRole.RIGHTTRIGGER),
    DPAD_UP(GamepadRole.DPUP),
    DPAD_DOWN(GamepadRole.DPDOWN),
    DPAD_LEFT(GamepadRole.DPLEFT),
    DPAD_RIGHT(GamepadRole.DPRIGHT),

    // evdev counts Y downward and X rightward, so up and left are the negative halves.
    LEFT_STICK_UP(GamepadRole.LEFTY, -1),
    LEFT_STICK_DOWN(GamepadRole.LEFTY, 1),
    LEFT_STICK_LEFT(GamepadRole.LEFTX, -1),
    LEFT_STICK_RIGHT(GamepadRole.LEFTX, 1),
    LEFT_STICK_CLICK(GamepadRole.LEFTSTICK),
    RIGHT_STICK_UP(GamepadRole.RIGHTY, -1),
    RIGHT_STICK_DOWN(GamepadRole.RIGHTY, 1),
    RIGHT_STICK_LEFT(GamepadRole.RIGHTX, -1),
    RIGHT_STICK_RIGHT(GamepadRole.RIGHTX, 1),
    RIGHT_STICK_CLICK(GamepadRole.RIGHTSTICK),
    VIEW(GamepadRole.BACK),
    MENU(GamepadRole.START),
    M1(GamepadRole.M1),
    M2(GamepadRole.M2),
    SYSTEM_HOME(GamepadRole.SYSTEM_HOME),
    SYSTEM_BACK(GamepadRole.SYSTEM_BACK),
}

/**
 * What the mirror's target declares, read from the device rather than assumed.
 *
 * The lesson this type exists to encode: the kernel silently drops an event whose code the target
 * does not declare, and Android maps the codes it does receive through the device's key layout file
 * — by code number, not by the name the kernel headers give the code. So both are read
 * from the device, never inferred. `keys` and `axes`
 * come from the device's capability bitmasks; the label maps come from its resolved `.kl`.
 */
data class TargetTraits(
    val keys: Set<Int>,
    val axes: Set<Int>,
    /** evdev key code -> Android button name (`BUTTON_A`…), from the key layout file. */
    val keyLabels: Map<Int, String> = emptyMap(),
    /** evdev axis code -> Android axis name (`X`, `RZ`, `LTRIGGER`…), from the key layout file. */
    val axisLabels: Map<Int, String> = emptyMap(),
    /** The device has rear buttons, M1 and M2. A bitmask that declares their codes does not say so. */
    val rearKeys: Boolean = false,
)

// Standard evdev codes, spelled out rather than pulled from a platform constant so the domain module
// stays free of Android.
private const val BTN_SOUTH = 0x130
private const val BTN_EAST = 0x131
private const val BTN_C = 0x132
private const val BTN_NORTH = 0x133
private const val BTN_WEST = 0x134
private const val BTN_Z = 0x135
private const val BTN_TL = 0x136
private const val BTN_TR = 0x137
internal const val BTN_TL2 = 0x138
internal const val BTN_TR2 = 0x139
private const val BTN_SELECT = 0x13a
private const val BTN_START = 0x13b
private const val BTN_THUMBL = 0x13d
private const val BTN_THUMBR = 0x13e
private const val BTN_DPAD_UP = 0x220
private const val BTN_DPAD_DOWN = 0x221
private const val BTN_DPAD_LEFT = 0x222
private const val BTN_DPAD_RIGHT = 0x223

private const val ABS_X = 0x00
private const val ABS_Y = 0x01
private const val ABS_Z = 0x02
private const val ABS_RX = 0x03
private const val ABS_RY = 0x04
private const val ABS_RZ = 0x05
private const val ABS_GAS = 0x09
private const val ABS_BRAKE = 0x0a
private const val ABS_HAT0X = 0x10
private const val ABS_HAT0Y = 0x11
private const val BTN_MODE = 0x13c
private const val KEY_HOME = 0x66
private const val KEY_HOMEPAGE = 0xac
private const val KEY_BACK = 0x9e

/**
 * What a Dock Pad (Players 2–4) declares in `multi_pad.c`, labelled the way Android's Generic.kl
 * reads a device it has no layout file for. The daemon treats it as a HID-layout target (right stick
 * on Z/RZ, triggers on BRAKE/GAS), and so does [mappingSlots] given these labels.
 */
val DOCK_PAD_TRAITS =
    TargetTraits(
        keys =
            setOf(
                BTN_SOUTH,
                BTN_EAST,
                BTN_NORTH,
                BTN_WEST,
                BTN_TL,
                BTN_TR,
                BTN_TL2,
                BTN_TR2,
                BTN_SELECT,
                BTN_START,
                BTN_MODE,
                BTN_THUMBL,
                BTN_THUMBR,
                BTN_DPAD_UP,
                BTN_DPAD_DOWN,
                BTN_DPAD_LEFT,
                BTN_DPAD_RIGHT,
                KEY_HOMEPAGE,
                KEY_BACK,
                BTN_C,
                BTN_Z,
            ),
        axes = setOf(ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y),
        keyLabels =
            mapOf(
                BTN_SOUTH to "BUTTON_A",
                BTN_EAST to "BUTTON_B",
                BTN_NORTH to "BUTTON_X",
                BTN_WEST to "BUTTON_Y",
                BTN_TL to "BUTTON_L1",
                BTN_TR to "BUTTON_R1",
                BTN_TL2 to "BUTTON_L2",
                BTN_TR2 to "BUTTON_R2",
                BTN_SELECT to "BUTTON_SELECT",
                BTN_START to "BUTTON_START",
                BTN_MODE to "BUTTON_MODE",
                BTN_THUMBL to "BUTTON_THUMBL",
                BTN_THUMBR to "BUTTON_THUMBR",
                KEY_HOMEPAGE to "HOME",
                KEY_BACK to "BACK",
            ),
        axisLabels =
            mapOf(
                ABS_X to "X",
                ABS_Y to "Y",
                ABS_Z to "Z",
                ABS_RZ to "RZ",
                ABS_GAS to "GAS",
                ABS_BRAKE to "BRAKE",
                ABS_HAT0X to "HAT_X",
                ABS_HAT0Y to "HAT_Y",
            ),
    )

/**
 * Build the slot list from what the target actually declares.
 *
 * Every decision here prefers the device's own answer over a convention:
 *
 * - **Face letters** come from the key layout file. On this firmware `0x133` is X and `0x134` is Y —
 *   the reverse of what the kernel header names (`BTN_NORTH`/`BTN_WEST`) suggest for an Xbox pad.
 *   Trust the layout file; the header names would label X and Y backwards.
 * - **The d-pad** goes to the hat when the target has one, because that is what a pad with a hat
 *   reports natively and what its key layout listens to; only a target without a hat gets the
 *   `BTN_DPAD_*` keys.
 * - **Triggers** go to the axes the layout calls triggers (`LTRIGGER`/`RTRIGGER`/`BRAKE`/`GAS`),
 *   staying analog; a target without trigger axes gets the `BTN_TL2`/`BTN_TR2` keys.
 * - **The right stick** is whichever declared pair is not spoken for by the triggers: `Z`/`RZ` on
 *   HID-style pads (this one), `RX`/`RY` on xpad-style pads where `Z`/`RZ` are the triggers.
 * - **M1 and M2** are `BTN_Z` and `BTN_C`, measured on the RP6, and only on a target with [TargetTraits.rearKeys].
 * - **Home** is `KEY_HOME` on the built-in pad, which this firmware goes home on although its layout file
 *   calls the code `MOVE_HOME`. A Dock Pad has no layout file of its own, so there it is `KEY_HOMEPAGE`,
 *   which Android's generic one calls `HOME`. `BTN_MODE` stands in on a target with neither.
 * - A control the target simply does not have produces no slot at all — a slot that can only ever
 *   feed dropped events is worse than its absence.
 */
fun mappingSlots(traits: TargetTraits): List<MappingSlot> =
    with(SlotBuilder(traits)) {
        addButtons()
        addTriggers()
        addDpad()
        addSticks()
        addOthers()
        addRear()
        addSystem()
        slots
    }

private class SlotBuilder(
    private val traits: TargetTraits,
) {
    val slots = mutableListOf<MappingSlot>()

    // Trigger axes: what the layout calls a trigger, wherever it lives.
    private val leftTrigger = axisLabelled(traits, setOf("LTRIGGER", "BRAKE"), ABS_BRAKE)
    private val rightTrigger = axisLabelled(traits, setOf("RTRIGGER", "GAS"), ABS_GAS)

    private fun key(code: Int) = code in traits.keys

    private fun axis(code: Int) = code in traits.axes

    // The code the layout file maps to this Android button, falling back to the Generic.kl
    // convention for a target whose layout we could not read.
    private fun labelled(
        label: String,
        fallback: Int,
    ): Int? {
        val code =
            traits.keyLabels.entries
                .firstOrNull { it.value == label }
                ?.key ?: fallback
        return code.takeIf(::key)
    }

    fun addButtons() {
        // Face buttons, lettered by the layout file.
        labelled("BUTTON_A", BTN_SOUTH)?.let {
            slots += MappingSlot("A", ControlRef.button(it), SlotIcon.A)
        }
        labelled("BUTTON_B", BTN_EAST)?.let {
            slots += MappingSlot("B", ControlRef.button(it), SlotIcon.B)
        }
        labelled("BUTTON_X", BTN_NORTH)?.let {
            slots += MappingSlot("X", ControlRef.button(it), SlotIcon.X)
        }
        labelled("BUTTON_Y", BTN_WEST)?.let {
            slots += MappingSlot("Y", ControlRef.button(it), SlotIcon.Y)
        }

        labelled("BUTTON_L1", BTN_TL)?.let {
            slots += MappingSlot("Left bumper", ControlRef.button(it), SlotIcon.LEFT_BUMPER)
        }
        labelled("BUTTON_R1", BTN_TR)?.let {
            slots += MappingSlot("Right bumper", ControlRef.button(it), SlotIcon.RIGHT_BUMPER)
        }
    }

    fun addTriggers() {
        when {
            leftTrigger != null ->
                slots += MappingSlot("Left trigger", ControlRef.half(leftTrigger, 1), SlotIcon.LEFT_TRIGGER)
            key(BTN_TL2) ->
                slots += MappingSlot("Left trigger", ControlRef.button(BTN_TL2), SlotIcon.LEFT_TRIGGER)
        }
        when {
            rightTrigger != null ->
                slots +=
                    MappingSlot("Right trigger", ControlRef.half(rightTrigger, 1), SlotIcon.RIGHT_TRIGGER)
            key(BTN_TR2) ->
                slots += MappingSlot("Right trigger", ControlRef.button(BTN_TR2), SlotIcon.RIGHT_TRIGGER)
        }
    }

    fun addDpad() {
        // D-pad: the hat when there is one, the key codes otherwise. evdev counts hat Y downward, so up
        // is the negative half.
        if (axis(ABS_HAT0X) && axis(ABS_HAT0Y)) {
            slots += MappingSlot("D-pad up", ControlRef.half(ABS_HAT0Y, -1), SlotIcon.DPAD_UP)
            slots += MappingSlot("D-pad down", ControlRef.half(ABS_HAT0Y, 1), SlotIcon.DPAD_DOWN)
            slots += MappingSlot("D-pad left", ControlRef.half(ABS_HAT0X, -1), SlotIcon.DPAD_LEFT)
            slots += MappingSlot("D-pad right", ControlRef.half(ABS_HAT0X, 1), SlotIcon.DPAD_RIGHT)
        } else if (key(BTN_DPAD_UP) || key(BTN_DPAD_DOWN) || key(BTN_DPAD_LEFT) || key(BTN_DPAD_RIGHT)) {
            if (key(BTN_DPAD_UP)) {
                slots += MappingSlot("D-pad up", ControlRef.button(BTN_DPAD_UP), SlotIcon.DPAD_UP)
            }
            if (key(BTN_DPAD_DOWN)) {
                slots += MappingSlot("D-pad down", ControlRef.button(BTN_DPAD_DOWN), SlotIcon.DPAD_DOWN)
            }
            if (key(BTN_DPAD_LEFT)) {
                slots += MappingSlot("D-pad left", ControlRef.button(BTN_DPAD_LEFT), SlotIcon.DPAD_LEFT)
            }
            if (key(BTN_DPAD_RIGHT)) {
                slots += MappingSlot("D-pad right", ControlRef.button(BTN_DPAD_RIGHT), SlotIcon.DPAD_RIGHT)
            }
        }
    }

    fun addSticks() {
        // Sticks. Up is the axis's NEGATIVE half: evdev counts Y downward.
        if (axis(ABS_X) && axis(ABS_Y)) {
            slots += MappingSlot("Left stick up", ControlRef.half(ABS_Y, -1), SlotIcon.LEFT_STICK_UP)
            slots += MappingSlot("Left stick down", ControlRef.half(ABS_Y, 1), SlotIcon.LEFT_STICK_DOWN)
            slots += MappingSlot("Left stick left", ControlRef.half(ABS_X, -1), SlotIcon.LEFT_STICK_LEFT)
            slots += MappingSlot("Left stick right", ControlRef.half(ABS_X, 1), SlotIcon.LEFT_STICK_RIGHT)
        }
        val taken = setOfNotNull(leftTrigger, rightTrigger)
        val rightPair =
            listOf(ABS_Z to ABS_RZ, ABS_RX to ABS_RY).firstOrNull { (x, y) ->
                axis(x) && axis(y) && x !in taken && y !in taken
            }
        if (rightPair != null) {
            val (rx, ry) = rightPair
            slots += MappingSlot("Right stick up", ControlRef.half(ry, -1), SlotIcon.RIGHT_STICK_UP)
            slots += MappingSlot("Right stick down", ControlRef.half(ry, 1), SlotIcon.RIGHT_STICK_DOWN)
            slots += MappingSlot("Right stick left", ControlRef.half(rx, -1), SlotIcon.RIGHT_STICK_LEFT)
            slots += MappingSlot("Right stick right", ControlRef.half(rx, 1), SlotIcon.RIGHT_STICK_RIGHT)
        }
    }

    fun addOthers() {
        labelled("BUTTON_SELECT", BTN_SELECT)?.let {
            slots += MappingSlot("View", ControlRef.button(it), SlotIcon.VIEW)
        }
        labelled("BUTTON_START", BTN_START)?.let {
            slots += MappingSlot("Menu", ControlRef.button(it), SlotIcon.MENU)
        }
        labelled("BUTTON_THUMBL", BTN_THUMBL)?.let {
            slots += MappingSlot("Left stick click", ControlRef.button(it), SlotIcon.LEFT_STICK_CLICK)
        }
        labelled("BUTTON_THUMBR", BTN_THUMBR)?.let {
            slots += MappingSlot("Right stick click", ControlRef.button(it), SlotIcon.RIGHT_STICK_CLICK)
        }
    }

    fun addRear() {
        if (!traits.rearKeys) return
        if (key(BTN_Z)) slots += MappingSlot("M1", ControlRef.button(BTN_Z), SlotIcon.M1)
        if (key(BTN_C)) slots += MappingSlot("M2", ControlRef.button(BTN_C), SlotIcon.M2)
    }

    fun addSystem() {
        // BTN_MODE is only a game button to Android, so it is the last resort.
        listOf(KEY_HOME, KEY_HOMEPAGE, BTN_MODE).firstOrNull(::key)?.let {
            slots += MappingSlot("Home", ControlRef.button(it), SlotIcon.SYSTEM_HOME)
        }
        if (key(KEY_BACK)) {
            slots += MappingSlot("Back", ControlRef.button(KEY_BACK), SlotIcon.SYSTEM_BACK)
        }
    }
}

private fun axisLabelled(
    traits: TargetTraits,
    labels: Set<String>,
    fallback: Int,
): Int? {
    val code =
        traits.axisLabels.entries
            .firstOrNull { it.value in labels }
            ?.key ?: fallback
    return code.takeIf { it in traits.axes }
}
