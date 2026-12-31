package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompileBindingsTest {
    private val slots = mappingSlots(odinFallbackTraits())
    private val hatPad = identitySources(slots)
    private val odin = odinFallbackTraits()
    private val odinLayout = Layout(odin.keys, odin.axes)

    @Test
    fun identityCompilesToNothing() {
        assertTrue(compileBindings(identitySources(slots), slots, Remaps()).isEmpty)
    }

    @Test
    fun stickExpandsToHalves() {
        // The pad's left stick X is axis 0x03 (an xpad-style RX), onto the target's ABS_X halves.
        val mapping = compileBindings(mapOf(GamepadRole.LEFTX to ControlRef.axis(0x03)), slots, Remaps())
        assertEquals(
            setOf(
                Binding(ControlRef.half(0x03, 1), ControlRef.half(0x00, 1)),
                Binding(ControlRef.half(0x03, -1), ControlRef.half(0x00, -1)),
            ),
            mapping.bindings.toSet(),
        )
    }

    @Test
    fun invertedAxisFlipsHalves() {
        val mapping = compileBindings(mapOf(GamepadRole.LEFTY to ControlRef.axis(0x01, -1)), slots, Remaps())
        assertEquals(
            setOf(
                Binding(ControlRef.half(0x01, -1), ControlRef.half(0x01, 1)),
                Binding(ControlRef.half(0x01, 1), ControlRef.half(0x01, -1)),
            ),
            mapping.bindings.toSet(),
        )
    }

    @Test
    fun swapFacePresetOnIdentity() {
        val mapping = compileBindings(identitySources(slots), slots, Remaps.swapFaceButtons())
        val byTarget = mapping.bindings.associate { it.target to it.source }
        // On the Odin layout file 0x130 is A, 0x131 B, 0x133 X, 0x134 Y.
        assertEquals(ControlRef.button(0x130), byTarget[ControlRef.button(0x131)])
        assertEquals(ControlRef.button(0x131), byTarget[ControlRef.button(0x130)])
        assertEquals(ControlRef.button(0x133), byTarget[ControlRef.button(0x134)])
        assertEquals(ControlRef.button(0x134), byTarget[ControlRef.button(0x133)])
        assertEquals(4, mapping.bindings.size)
    }

    @Test
    fun dpadAsLeftStickPreset() {
        val mapping = compileBindings(identitySources(slots), slots, Remaps.dpadAsLeftStick())
        assertTrue(Binding(ControlRef.half(0x11, -1), ControlRef.half(0x01, -1)) in mapping.bindings)
        assertTrue(Binding(ControlRef.half(0x10, 1), ControlRef.half(0x00, 1)) in mapping.bindings)
    }

    @Test
    fun aRemapOntoAStickKeepsThePhysicalStickInTheTable() {
        val mapping = compileBindings(identitySources(slots), slots, Remaps.dpadAsLeftStick())

        for ((code, direction) in listOf(0x00 to -1, 0x00 to 1, 0x01 to -1, 0x01 to 1)) {
            val own = ControlRef.half(code, direction)
            assertTrue(Binding(own, own) in mapping.bindings)
        }
        assertTrue(mapping.bindings.none { it.source.code == 0x02 || it.source.code == 0x05 })
    }

    @Test
    fun oneButtonOntoAStickDirectionKeepsBothHalvesOfThatAxis() {
        val remaps = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.LEFTX, 1)))

        for (target in listOf(odin, DOCK_PAD_TRAITS)) {
            val targetSlots = mappingSlots(target)
            val bindings = compileBindings(identitySources(targetSlots), targetSlots, remaps).bindings

            val fromStick = bindings.filter { it.source.kind != ControlKind.BUTTON }
            assertEquals(
                setOf(
                    Binding(ControlRef.half(0x00, -1), ControlRef.half(0x00, -1)),
                    Binding(ControlRef.half(0x00, 1), ControlRef.half(0x00, 1)),
                ),
                fromStick.toSet(),
            )
        }
    }

    @Test
    fun aRemapOntoTheRightStickKeepsAKernelLayoutPadsOwnRightStick() {
        // Its right stick is on RX (0x03), which the daemon moves onto the built-in pad's Z (0x02).
        val read = Layout(odin.keys, setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11))
        val sources = identitySources(slots, read, odinLayout)
        val remaps = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.RIGHTX, 1)))

        val bindings = compileBindings(sources, slots, remaps, read, odinLayout, guessed = sources.keys).bindings

        assertTrue(Binding(ControlRef.half(0x03, -1), ControlRef.half(0x02, -1)) in bindings)
        assertTrue(Binding(ControlRef.half(0x03, 1), ControlRef.half(0x02, 1)) in bindings)
    }

    @Test
    fun stickDirectionOntoButtonKeepsTheOtherHalfBound() {
        // Left stick up acts as A (0x130); down must still be bound to itself or the daemon would drop it.
        val remaps = Remaps(halves = mapOf(RoleTarget(GamepadRole.LEFTY, -1) to RoleTarget(GamepadRole.A)))
        val mapping = compileBindings(identitySources(slots), slots, remaps)
        val fromLeftY = mapping.bindings.filter { it.source.code == 0x01 && it.source.kind == ControlKind.HALF_AXIS }
        assertEquals(
            setOf(
                Binding(ControlRef.half(0x01, -1), ControlRef.button(0x130)),
                Binding(ControlRef.half(0x01, 1), ControlRef.half(0x01, 1)),
            ),
            fromLeftY.toSet(),
        )
    }

    @Test
    fun stickDirectionOntoOtherStickDirection() {
        val remaps = Remaps(halves = mapOf(RoleTarget(GamepadRole.LEFTX, 1) to RoleTarget(GamepadRole.LEFTX, -1)))
        val mapping = compileBindings(identitySources(slots), slots, remaps)
        assertEquals(
            setOf(
                Binding(ControlRef.half(0x00, 1), ControlRef.half(0x00, -1)),
                Binding(ControlRef.half(0x00, -1), ControlRef.half(0x00, -1)),
            ),
            mapping.bindings.toSet(),
        )
    }

    @Test
    fun remapToMissingRoleIsSkipped() {
        // A target without any right stick: a remap onto RIGHTX has nowhere to land, so A stays A.
        val noRightStick =
            odinFallbackTraits().let {
                TargetTraits(it.keys, it.axes - setOf(0x02, 0x05), it.keyLabels, it.axisLabels)
            }
        val small = mappingSlots(noRightStick)
        val remaps = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.RIGHTX, 1)))
        val mapping = compileBindings(mapOf(GamepadRole.A to ControlRef.button(0x131)), small, remaps)
        assertEquals(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130))), mapping.bindings)
    }

    @Test
    fun buttonOntoStickRoleDrivesPositiveHalf() {
        val remaps = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.LEFTX, 1)))
        val mapping = compileBindings(mapOf(GamepadRole.A to ControlRef.button(0x130)), slots, remaps)
        assertEquals(listOf(Binding(ControlRef.button(0x130), ControlRef.half(0x00, 1))), mapping.bindings)
    }

    @Test
    fun buttonOntoAWholeStickRoleDrivesThePositiveHalf() {
        val remaps = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.LEFTX)))
        val mapping = compileBindings(mapOf(GamepadRole.A to ControlRef.button(0x130)), slots, remaps)
        assertEquals(listOf(Binding(ControlRef.button(0x130), ControlRef.half(0x00, 1))), mapping.bindings)
    }

    @Test
    fun theOtherHalfOfARemappedHatStaysBound() {
        val remaps = Remaps(mapOf(GamepadRole.DPUP to RoleTarget(GamepadRole.A)))
        val mapping = compileBindings(hatPad, slots, remaps)
        assertEquals(
            setOf(
                Binding(ControlRef.half(0x11, -1), ControlRef.button(0x130)),
                Binding(ControlRef.half(0x11, 1), ControlRef.half(0x11, 1)),
            ),
            mapping.bindings.toSet(),
        )
    }

    @Test
    fun aHalfTheProfileDoesNotNameStillPassesWhenItsAxisIsClaimed() {
        val sources = mapOf(GamepadRole.DPUP to ControlRef.half(0x11, -1))
        val remaps = Remaps(mapOf(GamepadRole.DPUP to RoleTarget(GamepadRole.A)))
        val mapping = compileBindings(sources, slots, remaps)
        assertTrue(Binding(ControlRef.half(0x11, 1), ControlRef.half(0x11, 1)) in mapping.bindings)
    }

    @Test
    fun identityAxesTheDaemonWouldMoveStayBound() {
        // A pad with RX/RY is read as the kernel's layout, so unbound Z/RZ would reach the triggers.
        // This database entry puts its right stick there and its triggers on RX/RY.
        val read = Layout(setOf(0x130), setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05))
        val sources =
            mapOf(
                GamepadRole.RIGHTX to ControlRef.axis(0x02),
                GamepadRole.RIGHTY to ControlRef.axis(0x05),
                GamepadRole.LEFTTRIGGER to ControlRef.half(0x03, 1),
                GamepadRole.RIGHTTRIGGER to ControlRef.half(0x04, 1),
            )
        val bindings = compileBindings(sources, slots, Remaps(), read, odinLayout).bindings
        for ((code, direction) in listOf(0x02 to 1, 0x02 to -1, 0x05 to 1, 0x05 to -1)) {
            assertTrue(Binding(ControlRef.half(code, direction), ControlRef.half(code, direction)) in bindings)
        }
        assertTrue(Binding(ControlRef.half(0x03, 1), ControlRef.half(0x0a, 1)) in bindings)
    }

    @Test
    fun anUnprofiledKernelLayoutPadLeavesItsTriggersToTheDaemon() {
        val read = Layout(odin.keys, setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11))
        for (target in listOf(odin, DOCK_PAD_TRAITS)) {
            val targetSlots = mappingSlots(target)
            val targetLayout = Layout(target.keys, target.axes)
            val sources = identitySources(targetSlots, read, targetLayout)

            val bindings =
                compileBindings(sources, targetSlots, Remaps(), read, targetLayout, guessed = sources.keys)

            assertEquals(emptyList<Binding>(), bindings.bindings)
            assertEquals(ControlRef.axis(0x03), sources[GamepadRole.RIGHTX])
            assertEquals(ControlRef.half(0x02, 1), sources[GamepadRole.LEFTTRIGGER])
        }
    }

    @Test
    fun anUnprofiledKernelLayoutPadsRightStickCanStillBeRemapped() {
        val read = Layout(odin.keys, setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11))
        val sources = identitySources(slots, read, odinLayout)
        val remaps = Remaps(halves = mapOf(RoleTarget(GamepadRole.RIGHTY, -1) to RoleTarget(GamepadRole.A)))

        val bindings = compileBindings(sources, slots, remaps, read, odinLayout, guessed = sources.keys).bindings

        assertTrue(Binding(ControlRef.half(0x04, -1), ControlRef.button(0x130)) in bindings)
        assertTrue(Binding(ControlRef.half(0x04, 1), ControlRef.half(0x05, 1)) in bindings)
        assertTrue(bindings.none { it.source.code == 0x02 || it.source.code == 0x05 })
    }

    @Test
    fun anIdentityProfileInTheTargetsOwnLayoutStillCompilesToNothing() {
        assertTrue(compileBindings(hatPad, slots, Remaps(), odinLayout, odinLayout).isEmpty)
    }

    @Test
    fun withOnlyOneLayoutKnownNoAxisIsTakenToMove() {
        val sources = mapOf(GamepadRole.LEFTX to ControlRef.axis(0x00), GamepadRole.A to ControlRef.button(0x130))
        assertTrue(compileBindings(sources, slots, Remaps(), read = odinLayout).isEmpty)
        assertTrue(compileBindings(sources, slots, Remaps(), target = odinLayout).isEmpty)
    }

    @Test
    fun aGuessedAxisTheDaemonWouldSendBackwardsOrElsewhereStaysBound() {
        val guessed = setOf(GamepadRole.LEFTX)
        val inverted = mapOf(GamepadRole.LEFTX to ControlRef.axis(0x00, -1))
        val elsewhere = mapOf(GamepadRole.LEFTX to ControlRef.axis(0x01))
        for (sources in listOf(inverted, elsewhere)) {
            val compiled = compileBindings(sources, slots, Remaps(), odinLayout, odinLayout, guessed)
            assertEquals(compileBindings(sources, slots, Remaps(), odinLayout, odinLayout), compiled)
            assertTrue(compiled.bindings.size >= 2)
        }
    }

    @Test
    fun aStickDirectionOntoTheOtherStickKeepsThatSticksOwnAxisBound() {
        val remaps = Remaps(halves = mapOf(RoleTarget(GamepadRole.LEFTX, 1) to RoleTarget(GamepadRole.RIGHTX, 1)))

        val bindings = compileBindings(identitySources(slots), slots, remaps).bindings

        assertTrue(Binding(ControlRef.half(0x00, 1), ControlRef.half(0x02, 1)) in bindings)
        for (direction in listOf(-1, 1)) {
            val own = ControlRef.half(0x02, direction)
            assertTrue(Binding(own, own) in bindings)
        }
    }

    @Test
    fun aStickDirectionRemapDoesNotApplyToAStickReadFromAButton() {
        val remaps = Remaps(halves = mapOf(RoleTarget(GamepadRole.LEFTX, 1) to RoleTarget(GamepadRole.A)))

        val mapping = compileBindings(mapOf(GamepadRole.LEFTX to ControlRef.button(0x220)), slots, remaps)

        assertEquals(listOf(Binding(ControlRef.button(0x220), ControlRef.half(0x00, 1))), mapping.bindings)
    }

    @Test
    fun anAxisTheProfileNamesIsBoundEvenWhereTheDaemonWouldMoveItAnyway() {
        val read = Layout(odin.keys, setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11))
        val sources = mapOf(GamepadRole.RIGHTX to ControlRef.axis(0x03))

        val named = compileBindings(sources, slots, Remaps(), read, odinLayout).bindings

        assertTrue(Binding(ControlRef.half(0x03, 1), ControlRef.half(0x02, 1)) in named)
        assertTrue(compileBindings(sources, slots, Remaps(), read, odinLayout, guessed = sources.keys).isEmpty)
    }

    @Test
    fun selectAndStartCanPressHomeAndBack() {
        val dockPad = mappingSlots(DOCK_PAD_TRAITS)
        assertTrue(compileBindings(identitySources(dockPad), dockPad, Remaps()).bindings.isEmpty())

        val remaps =
            Remaps()
                .with(GamepadRole.BACK, RoleTarget(GamepadRole.SYSTEM_HOME))
                .with(GamepadRole.START, RoleTarget(GamepadRole.SYSTEM_BACK))
        assertEquals(
            setOf(
                Binding(ControlRef.button(0x13a), ControlRef.button(0xac)),
                Binding(ControlRef.button(0x13b), ControlRef.button(0x9e)),
            ),
            compileBindings(identitySources(dockPad), dockPad, remaps).bindings.toSet(),
        )
    }

    @Test
    fun aSavedHomeMappingKeepsTheButtonsOwnPlaceOnATargetWithNoHomeKey() {
        val noHome = DOCK_PAD_TRAITS.copy(keys = DOCK_PAD_TRAITS.keys - setOf(0x66, 0xac, 0x13c))
        val slots = mappingSlots(noHome)
        val remaps = Remaps().with(GamepadRole.BACK, RoleTarget(GamepadRole.SYSTEM_HOME))

        val bindings = compileBindings(identitySources(slots), slots, remaps).bindings

        assertTrue(bindings.all { it.source == it.target })
    }
}
