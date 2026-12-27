package com.odininputmirror.domain.model

import java.util.Locale

/**
 * What one end of a binding refers to.
 *
 * The wire values are the daemon's, because this travels to it as numbers. Naming a kind is what lets
 * the two ends disagree: a controller that reports its triggers as axes can still fill a button slot,
 * and a button can stand in for a stick direction — neither of which was expressible while buttons and
 * axes lived in separate tables that could not cross.
 */
enum class ControlKind(
    val wire: Int,
) {
    /** A button. Direction is meaningless and always stored as 0. */
    BUTTON(0),

    /** A whole axis. Direction is its orientation: 1 as-is, -1 flipped. */
    AXIS(1),

    /** One half of an axis's travel, measured from rest. Direction says which half. */
    HALF_AXIS(2),
}

/**
 * One end of a binding: which control, and — on an axis — which way.
 *
 * @param direction 1 or -1 on an axis; 0 on a button.
 */
data class ControlRef(
    val kind: ControlKind,
    val code: Int,
    val direction: Int = 0,
) {
    companion object {
        fun button(code: Int) = ControlRef(ControlKind.BUTTON, code)

        fun axis(
            code: Int,
            direction: Int = 1,
        ) = ControlRef(ControlKind.AXIS, code, if (direction < 0) -1 else 1)

        fun half(
            code: Int,
            direction: Int,
        ) = ControlRef(ControlKind.HALF_AXIS, code, if (direction < 0) -1 else 1)
    }
}

/** One remapped control: what the pad reports, and what the target should be told instead. */
data class Binding(
    val source: ControlRef,
    val target: ControlRef,
)

/**
 * A user-captured correction for a controller whose layout doesn't match what the mirror assumes.
 *
 * Codes are raw evdev codes on both sides, because that is what the daemon forwards. A control the
 * user skipped simply isn't here, and the daemon forwards it untouched — which is what makes "skip"
 * mean "leave this one alone" rather than "break it".
 */
data class ControllerMapping(
    val bindings: List<Binding> = emptyList(),
) {
    val isEmpty: Boolean get() = bindings.isEmpty()

    /** True when some binding already reads this exact control, so a second one would fight it. */
    fun claims(source: ControlRef): Boolean = bindings.any { it.source == source }
}

/**
 * Which controller a mapping belongs to.
 *
 * NOT the mirror source's own vendor:product: the handheld firmware republishes every external
 * controller as a twin under its own id (`2022:3001` on Retroid, `2020:0111` on Odin) and deletes the
 * original node, so that id is identical for every pad and collides with a built-in device. The real controller keeps its own entry in
 * `/proc/bus/input/devices`, and that is what identifies it.
 *
 * The model is vendor:product of the real pad. A pad with a stable id appends that id, so two
 * controllers of the same model keep separate mappings.
 */
@JvmInline
value class MappingKey(
    val value: String,
) {
    /** vendor:product, without a pad's stable id. */
    fun model(): MappingKey {
        val slash = value.indexOf('/')
        return if (slash < 0) this else MappingKey(value.substring(0, slash))
    }

    /** This model key, plus [stableId] when the pad has one. */
    fun withPad(stableId: String?): MappingKey =
        if (stableId.isNullOrBlank()) model() else MappingKey("${model().value}/$stableId")

    companion object {
        fun of(
            vendorId: Int,
            productId: Int,
        ): MappingKey = MappingKey(String.format(Locale.ROOT, "%04x:%04x", vendorId, productId))
    }
}
