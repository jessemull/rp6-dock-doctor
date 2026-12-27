package com.odininputmirror.domain.profile

private const val ABS_Z = 0x02
private const val ABS_RX = 0x03
private const val ABS_RY = 0x04
private const val ABS_RZ = 0x05
private const val ABS_GAS = 0x09
private const val ABS_BRAKE = 0x0a

private val KERNEL_TO_HID = mapOf(ABS_RX to ABS_Z, ABS_RY to ABS_RZ, ABS_Z to ABS_BRAKE, ABS_RZ to ABS_GAS)
private val HID_TO_KERNEL = mapOf(ABS_Z to ABS_RX, ABS_RZ to ABS_RY, ABS_BRAKE to ABS_Z, ABS_GAS to ABS_RZ)

private enum class AxisLayout { OTHER, KERNEL, HID }

private fun layoutOf(axes: Set<Int>): AxisLayout =
    when {
        ABS_RX in axes && ABS_RY in axes -> AxisLayout.KERNEL
        ABS_Z in axes && ABS_RZ in axes -> AxisLayout.HID
        else -> AxisLayout.OTHER
    }

/**
 * The axis the daemon writes an unbound [code] to, or null when it drops it: the same rule as
 * `mapping_unbound_axis_route` in `mapping.c`. The kernel's gamepad axes and plain HID's disagree
 * about what Z and RZ are.
 */
internal fun unboundAxisRoute(
    sourceAxes: Set<Int>,
    targetAxes: Set<Int>,
    code: Int,
): Int? {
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
