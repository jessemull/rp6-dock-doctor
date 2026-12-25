package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickRemapsTest {
    private val up = RoleTarget(GamepadRole.LEFTY, -1)

    @Test
    fun aStickDirectionActsAsItselfUntilRemapped() {
        assertEquals(up, Remaps().targetOf(up))
        val remaps = Remaps().with(up, RoleTarget(GamepadRole.A))
        assertEquals(RoleTarget(GamepadRole.A), remaps.targetOf(up))
        assertEquals(RoleTarget(GamepadRole.LEFTY, 1), remaps.targetOf(RoleTarget(GamepadRole.LEFTY, 1)))
    }

    @Test
    fun settingADirectionBackToItselfRemovesTheRemap() {
        val remaps = Remaps().with(up, RoleTarget(GamepadRole.A)).with(up, up)
        assertTrue(remaps.isEmpty)
    }

    @Test
    fun buttonRemapsAndDirectionRemapsLiveSideBySide() {
        val remaps = Remaps().with(up, RoleTarget(GamepadRole.A)).with(GamepadRole.B, RoleTarget(GamepadRole.X))
        assertEquals(RoleTarget(GamepadRole.A), remaps.targetOf(up))
        assertEquals(RoleTarget(GamepadRole.X), remaps.targetOf(RoleTarget(GamepadRole.B)))
        assertEquals(remaps, remaps.with(GamepadRole.Y, RoleTarget(GamepadRole.Y)))
    }

    @Test
    fun eachStickPressNamesItsFourDirections() {
        assertEquals(
            listOf(
                up,
                RoleTarget(GamepadRole.LEFTY, 1),
                RoleTarget(GamepadRole.LEFTX, -1),
                RoleTarget(GamepadRole.LEFTX, 1),
            ),
            stickDirections(GamepadRole.LEFTSTICK),
        )
        assertEquals(4, stickDirections(GamepadRole.RIGHTSTICK).size)
        assertTrue(stickDirections(GamepadRole.A).isEmpty())
    }
}
