package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Test

class FreshPressRemapsTest {
    @Test
    fun aControlPressedForSeveralStepsActsAsTheLast() {
        val remaps =
            remapsFromFreshPresses(
                listOf(
                    RoleTarget(GamepadRole.A) to CaptureResult.Button(0x13a),
                    RoleTarget(GamepadRole.X) to CaptureResult.Button(0x13a),
                ),
                { RoleTarget(GamepadRole.BACK) },
                Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A)),
            )
        assertEquals(RoleTarget(GamepadRole.X), remaps.targetOf(GamepadRole.BACK))
        // A control this walk did not press keeps the remap it already had.
        assertEquals(RoleTarget(GamepadRole.A), remaps.targetOf(GamepadRole.Y))
    }

    @Test
    fun thePressedControlActsAsTheAskedOneEvenOverAnOldSave() {
        val pads =
            mapOf(
                0x131 to RoleTarget(GamepadRole.B),
                0x133 to RoleTarget(GamepadRole.X),
                0x130 to RoleTarget(GamepadRole.A),
            )
        val presses =
            listOf(
                RoleTarget(GamepadRole.A) to CaptureResult.Button(0x131),
                RoleTarget(GamepadRole.B) to CaptureResult.Button(0x133),
                RoleTarget(GamepadRole.X) to CaptureResult.Button(0x130),
            )
        // The same three-way fix, as an earlier version saved it: the wrong way round.
        val old =
            Remaps()
                .with(GamepadRole.A, RoleTarget(GamepadRole.B))
                .with(GamepadRole.B, RoleTarget(GamepadRole.X))
                .with(GamepadRole.X, RoleTarget(GamepadRole.A))
        val roleOf = { press: CaptureResult -> pads[(press as CaptureResult.Button).code] }
        val saved = remapsFromFreshPresses(presses, roleOf, old)

        assertEquals(RoleTarget(GamepadRole.A), saved.targetOf(GamepadRole.B))
        assertEquals(RoleTarget(GamepadRole.B), saved.targetOf(GamepadRole.X))
        assertEquals(RoleTarget(GamepadRole.X), saved.targetOf(GamepadRole.A))
        assertEquals(saved, remapsFromFreshPresses(presses, roleOf, saved))
    }

    @Test
    fun aDockPadDpadPressMakesTheDpadActAsTheAskedControl() {
        // A real 8BitDo reports d-pad up as 0x220. The Dock Pad slot is a hat, so layout matching
        // would drop this press. The role that press currently is, is what save uses.
        val remaps =
            remapsFromFreshPresses(
                listOf(RoleTarget(GamepadRole.A) to CaptureResult.Button(0x220)),
                { press -> if ((press as CaptureResult.Button).code == 0x220) RoleTarget(GamepadRole.DPUP) else null },
                Remaps(),
            )
        assertEquals(RoleTarget(GamepadRole.A), remaps.targetOf(GamepadRole.DPUP))
    }

    @Test
    fun aStickHalfPressBecomesAHalfRemap() {
        val remaps =
            remapsFromFreshPresses(
                listOf(RoleTarget(GamepadRole.LEFTX, 1) to CaptureResult.AxisButton(0x03, 1)),
                { RoleTarget(GamepadRole.RIGHTX, 1) },
                Remaps(),
            )
        assertEquals(RoleTarget(GamepadRole.LEFTX, 1), remaps.targetOf(RoleTarget(GamepadRole.RIGHTX, 1)))
    }

    @Test
    fun anUnresolvedPressChangesNothing() {
        val before = Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A))
        val remaps =
            remapsFromFreshPresses(
                listOf(RoleTarget(GamepadRole.A) to CaptureResult.Button(0x131)),
                { null },
                before,
            )
        assertEquals(before, remaps)
    }
}
