package com.odininputmirror.ui

private const val FULL_TILT_PX_PER_S = 2_125f
private const val LONGEST_STEP_NANOS = 50_000_000L
private const val NANOS_PER_S = 1_000_000_000f

/**
 * How far the right stick, at [tilt] from -1 to 1, scrolls in the time since the last frame, so the speed
 * is the same at any refresh rate. A stall counts for one short step: the page must not jump after it.
 */
internal fun stickScrollPx(
    tilt: Float,
    elapsedNanos: Long,
): Float = tilt * FULL_TILT_PX_PER_S * elapsedNanos.coerceIn(0, LONGEST_STEP_NANOS) / NANOS_PER_S
