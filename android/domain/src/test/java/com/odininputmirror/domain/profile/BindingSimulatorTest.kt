package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BindingSimulatorTest {
    private val target = odinFallbackTraits()
    private val slots = mappingSlots(target)

    private fun simulator(
        mapping: ControllerMapping,
        sourceAxes: Set<Int> = target.axes,
        sourceRanges: Map<Int, AxisRange> = emptyMap(),
    ) = BindingSimulator(mapping, sourceAxes, target.axes, sourceRanges)

    @Test
    fun anUnboundControlPassesThroughUntouched() {
        val sim = simulator(ControllerMapping())
        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 1)), sim.apply(PadEvent(EV_KEY, 0x130, 1)))
        assertEquals(listOf(PadEvent(EV_ABS, 0x11, -1)), sim.apply(PadEvent(EV_ABS, 0x11, -1)))
    }

    @Test
    fun aWholeAxisBindingInvertsAndScales() {
        val range = AxisRange(0, 200, 100)
        val scaled =
            BindingSimulator(
                ControllerMapping(listOf(Binding(ControlRef.axis(0x00, 1), ControlRef.axis(0x01, -1)))),
                target.axes,
                target.axes,
                mapOf(0x00 to range),
                mapOf(0x01 to range),
            )
        assertEquals(listOf(PadEvent(EV_ABS, 0x01, 0)), scaled.apply(PadEvent(EV_ABS, 0x00, 200)))
        assertEquals(listOf(PadEvent(EV_ABS, 0x01, 200)), scaled.apply(PadEvent(EV_ABS, 0x00, 0)))
        assertEquals(listOf(PadEvent(EV_ABS, 0x01, 100)), scaled.apply(PadEvent(EV_ABS, 0x00, 100)))
        // Without ranges an axis passes through onto the target code.
        val plain =
            simulator(ControllerMapping(listOf(Binding(ControlRef.axis(0x00, 1), ControlRef.axis(0x01, -1)))))
        assertEquals(listOf(PadEvent(EV_ABS, 0x01, 40)), plain.apply(PadEvent(EV_ABS, 0x00, 40)))
    }

    @Test
    fun aButtonBindingMovesTheCodeAndKeepsTheValue() {
        val sim = simulator(ControllerMapping(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130)))))
        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 2)), sim.apply(PadEvent(EV_KEY, 0x131, 2)))
    }

    @Test
    fun aHatHalfOntoAButtonPressesAndReleasesOnce() {
        val sim = simulator(ControllerMapping(listOf(Binding(ControlRef.half(0x11, -1), ControlRef.button(0x220)))))
        assertEquals(listOf(PadEvent(EV_KEY, 0x220, 1)), sim.apply(PadEvent(EV_ABS, 0x11, -1)))
        assertTrue(sim.apply(PadEvent(EV_ABS, 0x11, -1)).isEmpty())
        assertEquals(listOf(PadEvent(EV_KEY, 0x220, 0)), sim.apply(PadEvent(EV_ABS, 0x11, 0)))
    }

    @Test
    fun aButtonOntoAHatHalfDrivesItFully() {
        val sim = simulator(ControllerMapping(listOf(Binding(ControlRef.button(0x220), ControlRef.half(0x11, -1)))))
        assertEquals(listOf(PadEvent(EV_ABS, 0x11, -1)), sim.apply(PadEvent(EV_KEY, 0x220, 1)))
        assertEquals(listOf(PadEvent(EV_ABS, 0x11, 0)), sim.apply(PadEvent(EV_KEY, 0x220, 0)))
    }

    @Test
    fun aTriggerPressesAButtonPastItsThresholdWithHysteresis() {
        val sim =
            simulator(
                ControllerMapping(listOf(Binding(ControlRef.half(0x0a, 1), ControlRef.button(0x136)))),
                sourceRanges = mapOf(0x0a to AxisRange(0, 255, 0)),
            )
        assertTrue(sim.apply(PadEvent(EV_ABS, 0x0a, 120)).isEmpty())
        assertEquals(listOf(PadEvent(EV_KEY, 0x136, 1)), sim.apply(PadEvent(EV_ABS, 0x0a, 150)))
        assertTrue(sim.apply(PadEvent(EV_ABS, 0x0a, 120)).isEmpty())
        assertEquals(listOf(PadEvent(EV_KEY, 0x136, 0)), sim.apply(PadEvent(EV_ABS, 0x0a, 100)))
    }

    @Test
    fun aDpadMappedToTheStickHoldsWhileTheStickMoves() {
        val mapping = compileBindings(identitySources(slots), slots, Remaps.dpadAsLeftStick())
        val full = AxisRange(-32768, 32767, 0)
        val sticks = mapOf(0x00 to full, 0x01 to full)
        val sim = BindingSimulator(mapping, target.axes, target.axes, sticks, sticks)

        fun x(
            code: Int,
            value: Int,
        ) = sim.apply(PadEvent(EV_ABS, code, value)).last { it.code == 0x00 }.value

        assertEquals(-32768, x(0x10, -1))
        // A nudge the same way changes nothing; the other way it takes off only what it pushes.
        assertEquals(-32768, x(0x00, -300))
        assertEquals(-32468, x(0x00, 300))
        assertEquals(-32768, x(0x00, 0))
        // A full push the other way meets it in the middle.
        assertEquals(0, x(0x00, 32767))
        assertEquals(-32768, x(0x00, 0))
        assertEquals(0, x(0x10, 0))
    }

    @Test
    fun aSharedButtonStaysDownUntilEveryControlLetsGo() {
        val sim = simulator(ControllerMapping(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130)))))
        sim.apply(PadEvent(EV_KEY, 0x130, 1))
        sim.apply(PadEvent(EV_KEY, 0x131, 1))
        assertEquals(emptyList<PadEvent>(), sim.apply(PadEvent(EV_KEY, 0x131, 0)))
        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 0)), sim.apply(PadEvent(EV_KEY, 0x130, 0)))
    }

    @Test
    fun aTriggerAndAButtonShareAButton() {
        val sim =
            simulator(
                ControllerMapping(
                    listOf(
                        Binding(ControlRef.half(0x0a, 1), ControlRef.button(0x130)),
                        Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                    ),
                ),
                sourceRanges = mapOf(0x0a to AxisRange(0, 255, 0)),
            )
        sim.apply(PadEvent(EV_ABS, 0x0a, 255))
        sim.apply(PadEvent(EV_KEY, 0x131, 1))
        assertEquals(emptyList<PadEvent>(), sim.apply(PadEvent(EV_ABS, 0x0a, 0)))
        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 0)), sim.apply(PadEvent(EV_KEY, 0x131, 0)))
    }

    @Test
    fun anUnboundKernelRightStickIsRoutedOntoTheHidOne() {
        // An xpad-style pad: right stick on RX/RY, which the Odin's pad reads as Z/RZ.
        val sim = simulator(ControllerMapping(), sourceAxes = setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05))
        assertEquals(listOf(PadEvent(EV_ABS, 0x02, 7)), sim.apply(PadEvent(EV_ABS, 0x03, 7)))
    }

    @Test
    fun aButtonIsWhatItPlaysAsNotWhatItIsNamed() {
        val mapping = ControllerMapping(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130))))
        val meaning = ControllerMeaning(mapping, target.axes, target.axes, slots)
        assertEquals(GamepadRole.A, meaning.roleOfButton(0x131))
        assertEquals(null, meaning.roleOfButton(0x2ff))
        // Target d-pad slots are the hat, so a BTN_DPAD press would otherwise resolve to nothing.
        assertEquals(GamepadRole.DPUP, meaning.roleOfButton(0x220))
        assertEquals(RoleTarget(GamepadRole.LEFTX, 1), meaning.roleTargetOfAxis(0x00, 1))
        val kernelTrigger =
            ControllerMeaning(
                ControllerMapping(
                    listOf(Binding(ControlRef.half(0x02, 1), ControlRef.half(0x0a, 1))),
                ),
                setOf(0x00, 0x01, 0x02, 0x05),
                target.axes,
                slots,
            )
        assertEquals(RoleTarget(GamepadRole.LEFTTRIGGER), kernelTrigger.roleTargetOfAxis(0x02, 1))
    }

    @Test
    fun aHatHalfIsWhatItPlaysAs() {
        val meaning = ControllerMeaning(ControllerMapping(), target.axes, target.axes, slots)
        assertEquals(GamepadRole.DPUP, meaning.roleOfAxis(0x11, -1))
        assertEquals(GamepadRole.DPDOWN, meaning.roleOfAxis(0x11, 1))
    }

    @Test
    fun synIsPassedOn() {
        val sim = simulator(ControllerMapping())
        assertEquals(listOf(PadEvent(0, 0, 0)), sim.apply(PadEvent(0, 0, 0)))
    }

    @Test
    fun targetRolesReadButtonsAndHatHalves() {
        val roles = TargetRoles(slots)
        assertEquals(listOf(RoleChange(GamepadRole.A, 0, true)), roles.changes(PadEvent(EV_KEY, 0x130, 1)))
        assertTrue(roles.changes(PadEvent(EV_KEY, 0x130, 2)).isEmpty())
        assertEquals(listOf(RoleChange(GamepadRole.A, 0, false)), roles.changes(PadEvent(EV_KEY, 0x130, 0)))
        assertEquals(
            listOf(RoleChange(GamepadRole.DPUP, 0, true)),
            roles.changes(PadEvent(EV_ABS, 0x11, -1)),
        )
        assertEquals(
            listOf(RoleChange(GamepadRole.DPUP, 0, false), RoleChange(GamepadRole.DPDOWN, 0, true)),
            roles.changes(PadEvent(EV_ABS, 0x11, 1)),
        )
    }

    @Test
    fun withNoRemapsTheControllerKeepsItsOwnMeaning() {
        // B's code bound to A by a remap: compiled without remaps, B is still B.
        val sources = identitySources(slots)
        val own = compileBindings(sources, slots, Remaps())
        val remapped = compileBindings(sources, slots, Remaps(mapOf(GamepadRole.B to RoleTarget(GamepadRole.A))))
        val roles = TargetRoles(slots)
        val press = PadEvent(EV_KEY, 0x131, 1)
        assertEquals(
            listOf(RoleChange(GamepadRole.B, 0, true)),
            simulator(own).apply(press).flatMap { roles.changes(it) },
        )
        assertEquals(
            listOf(RoleChange(GamepadRole.A, 0, true)),
            simulator(remapped).apply(press).flatMap { TargetRoles(slots).changes(it) },
        )
    }

    private companion object {
        const val EV_KEY = 0x01
        const val EV_ABS = 0x03
    }

    @Test
    fun aStickHeldAtStartStillCentresWhenARemapSharesIt() {
        val left = Binding(ControlRef.half(0, -1), ControlRef.half(0, -1))
        val right = Binding(ControlRef.half(0, 1), ControlRef.half(0, 1))
        val held = mapOf(0 to AxisRange(-32767, 32767, rest = 20000))
        val centred = mapOf(0 to AxisRange(-32767, 32767, rest = 0))
        val simulator = BindingSimulator(ControllerMapping(listOf(left, right)), setOf(0), setOf(0), held, centred)

        assertEquals(0, simulator.apply(PadEvent(3, 0, 0)).last().value)
    }
}
