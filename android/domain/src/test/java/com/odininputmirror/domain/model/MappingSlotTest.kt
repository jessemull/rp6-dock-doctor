package com.odininputmirror.domain.model

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MappingSlotTest {
    @Test
    fun everySlotHasADistinctTarget() {
        // A duplicate would mean two rows in the list quietly overwriting each other's binding.
        val targets = mappingSlots(odinFallbackTraits()).map { it.target }
        assertEquals(targets.size, targets.toSet().size)
    }

    @Test
    fun odinTraitsProduceTheMeasuredTargets() {
        // Regression pinned to what was measured on the device: dpad on the hat, right stick on
        // Z/RZ, triggers on BRAKE/GAS — the codes the internal pad declares, none of the ones it
        // does not. None of these may be assumed.
        val byLabel = mappingSlots(odinFallbackTraits()).associateBy { it.label }

        assertEquals(ControlRef.half(0x11, -1), byLabel.getValue("D-pad up").target)
        assertEquals(ControlRef.half(0x10, 1), byLabel.getValue("D-pad right").target)
        assertEquals(ControlRef.half(0x05, -1), byLabel.getValue("Right stick up").target)
        assertEquals(ControlRef.half(0x02, 1), byLabel.getValue("Right stick right").target)
        assertEquals(ControlRef.half(0x0a, 1), byLabel.getValue("Left trigger").target)
        assertEquals(ControlRef.half(0x09, 1), byLabel.getValue("Right trigger").target)
    }

    @Test
    fun faceLettersFollowTheKeyLayoutFileNotTheHeaderNames() {
        // The firmware's .kl says 0x133 is X and 0x134 is Y — the reverse of what the kernel names
        // (BTN_NORTH/BTN_WEST) suggest for an Xbox pad. The slot list follows the file, so the
        // X slot's target is 0x133 and the Y slot's target is 0x134.
        val byLabel = mappingSlots(odinFallbackTraits()).associateBy { it.label }

        assertEquals(ControlRef.button(0x133), byLabel.getValue("X").target)
        assertEquals(ControlRef.button(0x134), byLabel.getValue("Y").target)
    }

    @Test
    fun xpadStyleTargetGetsRxRyStickAndZRzTriggers() {
        // The other common family: no pedal axes, Z/RZ are the triggers (so says the layout file)
        // and the right stick lives on RX/RY. The trigger axes must not be offered as a stick.
        val xpad =
            TargetTraits(
                keys = setOf(0x130, 0x131, 0x133, 0x134, 0x220, 0x221, 0x222, 0x223),
                axes = setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05),
                axisLabels = mapOf(0x02 to "LTRIGGER", 0x05 to "RTRIGGER"),
            )
        val byLabel = mappingSlots(xpad).associateBy { it.label }

        assertEquals(ControlRef.half(0x02, 1), byLabel.getValue("Left trigger").target)
        assertEquals(ControlRef.half(0x03, -1), byLabel.getValue("Right stick left").target)
        assertEquals(ControlRef.half(0x04, -1), byLabel.getValue("Right stick up").target)
    }

    @Test
    fun dockPadTraitsPutTheRightStickOnZAndRz() {
        val byLabel = mappingSlots(DOCK_PAD_TRAITS).associateBy { it.label }

        assertEquals(ControlRef.half(0x05, -1), byLabel.getValue("Right stick up").target)
        assertEquals(ControlRef.half(0x02, 1), byLabel.getValue("Right stick right").target)
        assertEquals(ControlRef.half(0x0a, 1), byLabel.getValue("Left trigger").target)
        assertEquals(ControlRef.half(0x09, 1), byLabel.getValue("Right trigger").target)
        assertEquals(ControlRef.button(0x130), byLabel.getValue("A").target)
    }

    @Test
    fun aTargetWithoutAHatFallsBackToDpadKeys() {
        val traits =
            TargetTraits(
                keys = setOf(0x130, 0x220, 0x221, 0x222, 0x223),
                axes = setOf(0x00, 0x01),
            )
        val byLabel = mappingSlots(traits).associateBy { it.label }

        assertEquals(ControlRef.button(0x220), byLabel.getValue("D-pad up").target)
    }

    @Test
    fun dpadButtonSlotsAreOnlyCreatedForDeclaredKeys() {
        val traits =
            TargetTraits(
                keys = setOf(0x220),
                axes = setOf(0x00, 0x01),
            )
        val labels = mappingSlots(traits).map { it.label }

        assertTrue("D-pad up" in labels)
        assertTrue("D-pad down" !in labels)
        assertTrue("D-pad left" !in labels)
        assertTrue("D-pad right" !in labels)
    }

    @Test
    fun aControlTheTargetLacksProducesNoSlot() {
        // A slot that can only feed events the kernel drops is worse than its absence.
        val minimal = TargetTraits(keys = setOf(0x130, 0x131), axes = setOf(0x00, 0x01))
        val labels = mappingSlots(minimal).map { it.label }

        assertTrue("Right stick up" !in labels)
        assertTrue("D-pad up" !in labels)
        assertTrue("Left trigger" !in labels)
        assertTrue("Left stick up" in labels)
        assertTrue("A" in labels)
    }

    @Test
    fun eachStickDirectionTakesADistinctHalfOfItsAxis() {
        // The pair that has to be right for a stick to work at all: up and down are the two halves of
        // one axis, and giving them the same half leaves the stick able to move only one way.
        val left = mappingSlots(odinFallbackTraits()).filter { it.role in setOf(GamepadRole.LEFTX, GamepadRole.LEFTY) }

        assertEquals(4, left.size)
        assertTrue(left.all { it.target.kind == ControlKind.HALF_AXIS })
        val up = left.first { it.label.endsWith("up") }.target
        val down = left.first { it.label.endsWith("down") }.target
        assertEquals(up.code, down.code)
        assertEquals(-up.direction, down.direction)
        // evdev counts Y downward, so up is the negative half. Backwards here means an inverted stick.
        assertEquals(-1, up.direction)
    }

    @Test
    fun slotsCarryRoles() {
        val byIcon = mappingSlots(odinFallbackTraits()).associateBy { it.icon }
        assertEquals(GamepadRole.A, byIcon.getValue(SlotIcon.A).role)
        assertEquals(0, byIcon.getValue(SlotIcon.A).roleDirection)
        assertEquals(GamepadRole.LEFTY, byIcon.getValue(SlotIcon.LEFT_STICK_UP).role)
        assertEquals(-1, byIcon.getValue(SlotIcon.LEFT_STICK_UP).roleDirection)
        assertEquals(GamepadRole.RIGHTX, byIcon.getValue(SlotIcon.RIGHT_STICK_RIGHT).role)
        assertEquals(1, byIcon.getValue(SlotIcon.RIGHT_STICK_RIGHT).roleDirection)
        assertEquals(GamepadRole.LEFTTRIGGER, byIcon.getValue(SlotIcon.LEFT_TRIGGER).role)
    }

    @Test
    fun rolesRoundTripThroughSdlNames() {
        GamepadRole.entries.forEach { assertEquals(it, GamepadRole.fromSdl(it.sdlName)) }
        assertEquals(null, GamepadRole.fromSdl("misc1"))
    }

    @Test
    fun slotsComeInPadOrder() {
        // The remap list shows the controls in this order. Setup walks them in its own.
        val sticksAndRest =
            listOf(
                "Left stick up",
                "Left stick down",
                "Left stick left",
                "Left stick right",
                "Right stick up",
                "Right stick down",
                "Right stick left",
                "Right stick right",
                "View",
                "Menu",
                "Left stick click",
                "Right stick click",
            )
        val dpad = listOf("D-pad up", "D-pad down", "D-pad left", "D-pad right")
        val top = listOf("A", "B", "X", "Y", "Left bumper", "Right bumper", "Left trigger", "Right trigger")

        assertEquals(top + dpad + sticksAndRest + "Home", mappingSlots(odinFallbackTraits()).map { it.label })
        val dpadAndBack = setOf(0x220, 0x221, 0x222, 0x223, 0x9e)
        val noHat =
            odinFallbackTraits().let { it.copy(keys = it.keys + dpadAndBack, axes = it.axes - setOf(0x10, 0x11)) }
        assertEquals(top + dpad + sticksAndRest + "Home" + "Back", mappingSlots(noHat).map { it.label })
    }

    @Test
    fun triggersWithNoAxisFallBackToTheirButtons() {
        val byLabel =
            mappingSlots(TargetTraits(keys = setOf(0x138, 0x139), axes = emptySet())).associateBy { it.label }

        assertEquals(ControlRef.button(0x138), byLabel.getValue("Left trigger").target)
        assertEquals(ControlRef.button(0x139), byLabel.getValue("Right trigger").target)
        assertEquals(2, byLabel.size)
    }

    @Test
    fun eachDpadKeyGetsItsOwnSlotWithoutTheOthers() {
        val keys = mapOf(0x220 to "D-pad up", 0x221 to "D-pad down", 0x222 to "D-pad left", 0x223 to "D-pad right")
        for ((code, label) in keys) {
            val slots = mappingSlots(TargetTraits(keys = setOf(code), axes = emptySet()))
            assertEquals(listOf(label to ControlRef.button(code)), slots.map { it.label to it.target })
        }
    }

    @Test
    fun halfAPairOfAxesMakesNoStickOrHat() {
        for (axis in listOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11)) {
            assertEquals(emptyList<MappingSlot>(), mappingSlots(TargetTraits(keys = emptySet(), axes = setOf(axis))))
        }
    }

    @Test
    fun theRightStickIsOnZAndRzWhenBothPairsAreFree() {
        val traits = TargetTraits(keys = emptySet(), axes = setOf(0x02, 0x03, 0x04, 0x05))
        val byLabel = mappingSlots(traits).associateBy { it.label }

        assertEquals(ControlRef.half(0x02, 1), byLabel.getValue("Right stick right").target)
        assertEquals(ControlRef.half(0x05, -1), byLabel.getValue("Right stick up").target)
    }

    @Test
    fun oneTriggerOnZOrRzIsEnoughToMoveTheRightStick() {
        for (trigger in listOf(0x02 to "LTRIGGER", 0x05 to "RTRIGGER")) {
            val traits =
                TargetTraits(keys = emptySet(), axes = setOf(0x02, 0x03, 0x04, 0x05), axisLabels = mapOf(trigger))
            val byLabel = mappingSlots(traits).associateBy { it.label }

            assertEquals("$trigger", ControlRef.half(0x03, 1), byLabel.getValue("Right stick right").target)
            assertEquals("$trigger", ControlRef.half(0x04, -1), byLabel.getValue("Right stick up").target)
        }
    }

    @Test
    fun homeAndBackAreOfferedAsTheTargetDeclaresThem() {
        fun codes(traits: TargetTraits) =
            mappingSlots(traits).filter { it.role.isSystem }.associate { it.role to it.target.code }

        val builtIn = TargetTraits(keys = setOf(0x130, 0x66, 0x9e, 0x13c), axes = emptySet())
        assertEquals(mapOf(GamepadRole.SYSTEM_HOME to 0x66, GamepadRole.SYSTEM_BACK to 0x9e), codes(builtIn))
        assertEquals(mapOf(GamepadRole.SYSTEM_HOME to 0xac, GamepadRole.SYSTEM_BACK to 0x9e), codes(DOCK_PAD_TRAITS))
        assertEquals(emptyMap<GamepadRole, Int>(), codes(TargetTraits(keys = setOf(0x130), axes = emptySet())))
        val gameOnly = TargetTraits(keys = setOf(0x130, 0x13c), axes = emptySet())
        assertEquals(mapOf(GamepadRole.SYSTEM_HOME to 0x13c), codes(gameOnly))
    }

    @Test
    fun rearButtonsAreSlotsOnlyOnAHandheldThatHasThem() {
        val plain = odinFallbackTraits()

        fun rear(traits: TargetTraits) =
            mappingSlots(traits).filter { it.role.isRearKey }.associate { it.role to it.target.code }

        assertEquals(mapOf(GamepadRole.M1 to 0x135, GamepadRole.M2 to 0x132), rear(plain.copy(rearKeys = true)))
        assertEquals(emptyMap<GamepadRole, Int>(), rear(plain))
        assertEquals(emptyMap<GamepadRole, Int>(), rear(DOCK_PAD_TRAITS))
    }
}
