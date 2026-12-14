package com.odininputmirror.domain.fixtures

import com.odininputmirror.domain.model.TargetTraits

/**
 * Measured offline target layouts for unit tests only.
 *
 * Production editors always read live traits via InputDeviceRepository and never call these.
 */

// Standard evdev codes (domain stays free of Android constants).
private const val BTN_SOUTH = 0x130
private const val BTN_EAST = 0x131
private const val BTN_NORTH = 0x133
private const val BTN_WEST = 0x134
private const val BTN_TL = 0x136
private const val BTN_TR = 0x137
private const val BTN_TL2 = 0x138
private const val BTN_TR2 = 0x139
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
private const val ABS_RZ = 0x05
private const val ABS_GAS = 0x09
private const val ABS_BRAKE = 0x0a
private const val ABS_HAT0X = 0x10
private const val ABS_HAT0Y = 0x11

/**
 * Odin 2 internal pad (Xbox mode): `/proc` `ABS=30627` and `Vendor_2020_Product_0112.kl`.
 */
fun odinFallbackTraits(): TargetTraits = TargetTraits(
    keys = setOf(
        BTN_SOUTH, BTN_EAST, 0x132, BTN_NORTH, BTN_WEST, 0x135, BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
        BTN_SELECT, BTN_START, 0x13c, BTN_THUMBL, BTN_THUMBR,
        BTN_DPAD_UP, BTN_DPAD_DOWN, BTN_DPAD_LEFT, BTN_DPAD_RIGHT,
    ),
    axes = setOf(ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y),
    keyLabels = mapOf(
        BTN_SOUTH to "BUTTON_A", BTN_EAST to "BUTTON_B",
        BTN_NORTH to "BUTTON_X", BTN_WEST to "BUTTON_Y",
        BTN_TL to "BUTTON_L1", BTN_TR to "BUTTON_R1",
        BTN_TL2 to "BUTTON_L2", BTN_TR2 to "BUTTON_R2",
        BTN_SELECT to "BUTTON_SELECT", BTN_START to "BUTTON_START",
        BTN_THUMBL to "BUTTON_THUMBL", BTN_THUMBR to "BUTTON_THUMBR",
    ),
    axisLabels = mapOf(
        ABS_X to "X", ABS_Y to "Y", ABS_Z to "Z", ABS_RZ to "RZ",
        ABS_GAS to "RTRIGGER", ABS_BRAKE to "LTRIGGER",
        ABS_HAT0X to "HAT_X", ABS_HAT0Y to "HAT_Y",
    ),
)

/**
 * Retroid Pocket 6 built-in pad target layout (vendor `0x2022`, product `0x3001`, Xbox face mapping).
 * Same HID-style axis set as the measured Odin Xbox pad: sticks on X/Y + Z/RZ, triggers on BRAKE/GAS,
 * d-pad on the hat. Used by tests that exercise the RP6-shaped slot list.
 */
fun rp6FallbackTraits(): TargetTraits = TargetTraits(
    keys = setOf(
        BTN_SOUTH, BTN_EAST, BTN_NORTH, BTN_WEST, BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
        BTN_SELECT, BTN_START, BTN_THUMBL, BTN_THUMBR,
        BTN_DPAD_UP, BTN_DPAD_DOWN, BTN_DPAD_LEFT, BTN_DPAD_RIGHT,
    ),
    axes = setOf(ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y),
    keyLabels = mapOf(
        BTN_SOUTH to "BUTTON_A", BTN_EAST to "BUTTON_B",
        BTN_NORTH to "BUTTON_X", BTN_WEST to "BUTTON_Y",
        BTN_TL to "BUTTON_L1", BTN_TR to "BUTTON_R1",
        BTN_TL2 to "BUTTON_L2", BTN_TR2 to "BUTTON_R2",
        BTN_SELECT to "BUTTON_SELECT", BTN_START to "BUTTON_START",
        BTN_THUMBL to "BUTTON_THUMBL", BTN_THUMBR to "BUTTON_THUMBR",
    ),
    axisLabels = mapOf(
        ABS_X to "X", ABS_Y to "Y", ABS_Z to "Z", ABS_RZ to "RZ",
        ABS_GAS to "RTRIGGER", ABS_BRAKE to "LTRIGGER",
        ABS_HAT0X to "HAT_X", ABS_HAT0Y to "HAT_Y",
    ),
)
