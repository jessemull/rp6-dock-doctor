package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pad that reports each trigger as an axis and as a button (BTN_TL2, BTN_TR2). */
class RemappedTriggerButtonTest {
    private val pad = Layout((0x130..0x13e).toSet(), setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11))

    @Test
    fun theButtonIsSilentWhenItsTriggerActsAsAFaceButton() {
        val sim = play(Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.A)))

        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 1)), sim.apply(PadEvent(EV_ABS, 0x02, 255)))
        assertTrue(sim.apply(PadEvent(EV_KEY, TL2, 1)).isEmpty())
        assertTrue(sim.apply(PadEvent(EV_KEY, TL2, 0)).isEmpty())
        assertEquals(listOf(PadEvent(EV_KEY, TR2, 1)), sim.apply(PadEvent(EV_KEY, TR2, 1)))
    }

    @Test
    fun theButtonsFollowSwappedTriggers() {
        val swapped =
            Remaps()
                .with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.RIGHTTRIGGER))
                .with(GamepadRole.RIGHTTRIGGER, RoleTarget(GamepadRole.LEFTTRIGGER))
        val sim = play(swapped)

        assertEquals(listOf(PadEvent(EV_KEY, TR2, 1)), sim.apply(PadEvent(EV_KEY, TL2, 1)))
        assertEquals(listOf(PadEvent(EV_KEY, TL2, 1)), sim.apply(PadEvent(EV_KEY, TR2, 1)))
    }

    @Test
    fun theButtonIsSilentWhenTheOtherTriggerHasNone() {
        val target = DOCK_PAD_TRAITS.copy(keys = DOCK_PAD_TRAITS.keys - TR2)
        val sim = play(Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.RIGHTTRIGGER)), target)

        assertTrue(sim.apply(PadEvent(EV_KEY, TL2, 1)).isEmpty())
    }

    @Test
    fun theButtonIsSilentOnTheBuiltInPadToo() {
        val sim = play(Remaps().with(GamepadRole.RIGHTTRIGGER, RoleTarget(GamepadRole.B)), odinFallbackTraits())

        assertTrue(sim.apply(PadEvent(EV_KEY, TR2, 1)).isEmpty())
    }

    @Test
    fun aTriggerLeftAloneKeepsItsButton() {
        assertTrue(compile(Remaps()).bindings.none { it.source.code == TL2 || it.source.code == TR2 })
        val face = Remaps().with(GamepadRole.A, RoleTarget(GamepadRole.LEFTTRIGGER))
        assertTrue(compile(face).bindings.none { it.source.code == TL2 || it.source.code == TR2 })
    }

    @Test
    fun aButtonThatPlaysAnotherRoleKeepsIt() {
        val sources =
            identitySources(slots(DOCK_PAD_TRAITS), pad, layout(DOCK_PAD_TRAITS)) +
                (GamepadRole.BACK to ControlRef.button(TL2))
        val mapping = compile(Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.A)), sources = sources)

        assertEquals(listOf(0x13a), mapping.bindings.filter { it.source.code == TL2 }.map { it.target.code })
    }

    /** As the controller database describes many pads: the trigger is its button, the axis goes unnamed. */
    @Test
    fun theAxisFollowsWhenTheTriggerIsReadFromItsButton() {
        val hid = Layout(pad.keys, DOCK_PAD_TRAITS.axes)
        val named =
            identitySources(slots(DOCK_PAD_TRAITS), hid, layout(DOCK_PAD_TRAITS)) +
                mapOf(
                    GamepadRole.LEFTTRIGGER to ControlRef.button(TL2),
                    GamepadRole.RIGHTTRIGGER to ControlRef.button(TR2),
                )
        val face = Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.A))
        val sim = play(face, read = hid, sources = named)
        assertEquals(listOf(PadEvent(EV_KEY, 0x130, 1)), sim.apply(PadEvent(EV_KEY, TL2, 1)))
        assertTrue(sim.apply(PadEvent(EV_ABS, BRAKE, 255)).isEmpty())
        assertEquals(listOf(PadEvent(EV_ABS, GAS, 255)), sim.apply(PadEvent(EV_ABS, GAS, 255)))

        val other = Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.RIGHTTRIGGER))
        assertEquals(
            listOf(PadEvent(EV_ABS, GAS, 255)),
            play(other, read = hid, sources = named).apply(PadEvent(EV_ABS, BRAKE, 255)),
        )
    }

    /** Only one trigger moved: the other's own axis must not overwrite what now drives it. */
    @Test
    fun movingOneButtonNamedTriggerOntoTheOtherKeepsBoth() {
        val hid = Layout(pad.keys, DOCK_PAD_TRAITS.axes)
        val named =
            identitySources(slots(DOCK_PAD_TRAITS), hid, layout(DOCK_PAD_TRAITS)) +
                mapOf(
                    GamepadRole.LEFTTRIGGER to ControlRef.button(TL2),
                    GamepadRole.RIGHTTRIGGER to ControlRef.button(TR2),
                )
        val moved = Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.RIGHTTRIGGER))
        val sim = play(moved, read = hid, sources = named)

        sim.apply(PadEvent(EV_ABS, BRAKE, 255))
        sim.apply(PadEvent(EV_ABS, GAS, 255))
        assertTrue(sim.apply(PadEvent(EV_ABS, GAS, 0)).none { it == PadEvent(EV_ABS, GAS, 0) })
    }

    @Test
    fun aPadWithOnlyTheButtonKeepsIt() {
        val digital = Layout(pad.keys, setOf(0x00, 0x01, 0x02, 0x05, 0x10, 0x11))
        val remaps = Remaps().with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.A))

        assertTrue(compile(remaps, read = digital).bindings.none { it.source.code == TL2 })
    }

    private fun play(
        remaps: Remaps,
        target: TargetTraits = DOCK_PAD_TRAITS,
        read: Layout = pad,
        sources: Map<GamepadRole, ControlRef> = identitySources(slots(target), read, layout(target)),
    ): BindingSimulator {
        val triggers = if (0x03 in read.axes) setOf(0x02, 0x05) else setOf(BRAKE, GAS)
        val ranges = read.axes.associateWith { if (it in triggers) AxisRange(0, 255, 0) else STICK }
        return BindingSimulator(
            compile(remaps, target, read, sources),
            read.axes,
            target.axes,
            ranges,
            target.axes.associateWith { AxisRange(0, 255, 0) },
        )
    }

    private fun compile(
        remaps: Remaps,
        target: TargetTraits = DOCK_PAD_TRAITS,
        read: Layout = pad,
        sources: Map<GamepadRole, ControlRef> =
            identitySources(slots(target), read, layout(target)),
    ): ControllerMapping = compileBindings(sources, slots(target), remaps, read, layout(target), sources.keys)

    private fun slots(target: TargetTraits) = mappingSlots(target)

    private fun layout(target: TargetTraits) = Layout(target.keys, target.axes)

    private companion object {
        const val EV_KEY = 0x01
        const val EV_ABS = 0x03
        const val TL2 = 0x138
        const val TR2 = 0x139
        const val GAS = 0x09
        const val BRAKE = 0x0a
        val STICK = AxisRange(-32768, 32767, 0)
    }
}
