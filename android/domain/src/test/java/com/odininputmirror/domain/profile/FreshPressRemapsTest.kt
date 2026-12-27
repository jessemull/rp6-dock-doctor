package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Test

class FreshPressRemapsTest {
    @Test
    fun twoControlsCanBothActAsTheSameRole() {
        val remaps =
            remapsFromFreshPresses(
                listOf(
                    RoleTarget(GamepadRole.A) to CaptureResult.Button(0x13a),
                    RoleTarget(GamepadRole.B) to CaptureResult.Button(0x13a),
                    RoleTarget(GamepadRole.X) to CaptureResult.Button(0x13a),
                ),
                { RoleTarget(GamepadRole.BACK) },
                Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A)),
            )
        assertEquals(RoleTarget(GamepadRole.BACK), remaps.targetOf(GamepadRole.A))
        assertEquals(RoleTarget(GamepadRole.BACK), remaps.targetOf(GamepadRole.B))
        assertEquals(RoleTarget(GamepadRole.BACK), remaps.targetOf(GamepadRole.X))
        // A control this walk did not press keeps the remap it already had.
        assertEquals(RoleTarget(GamepadRole.A), remaps.targetOf(GamepadRole.Y))
    }

    @Test
    fun aDockPadDpadPressBecomesARemapOfTheAskedControl() {
        // A real 8BitDo reports d-pad up as 0x220. The Dock Pad slot is a hat, so layout matching
        // would drop this press. The role that press currently is, is what save uses.
        val remaps =
            remapsFromFreshPresses(
                listOf(RoleTarget(GamepadRole.A) to CaptureResult.Button(0x220)),
                { press -> if ((press as CaptureResult.Button).code == 0x220) RoleTarget(GamepadRole.DPUP) else null },
                Remaps(),
            )
        assertEquals(RoleTarget(GamepadRole.DPUP), remaps.targetOf(GamepadRole.A))
    }

    @Test
    fun aStickHalfPressBecomesAHalfRemap() {
        val remaps =
            remapsFromFreshPresses(
                listOf(RoleTarget(GamepadRole.LEFTX, 1) to CaptureResult.AxisButton(0x03, 1)),
                { RoleTarget(GamepadRole.RIGHTX, 1) },
                Remaps(),
            )
        assertEquals(RoleTarget(GamepadRole.RIGHTX, 1), remaps.targetOf(RoleTarget(GamepadRole.LEFTX, 1)))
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
