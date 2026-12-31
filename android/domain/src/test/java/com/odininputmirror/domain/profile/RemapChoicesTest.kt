package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemapChoicesTest {
    private val slots = mappingSlots(odinFallbackTraits())

    @Test
    fun choicesAreButtonRolesAndStickHalves() {
        val choices = remapChoices(slots)
        assertTrue(RoleTarget(GamepadRole.A) in choices)
        assertTrue(RoleTarget(GamepadRole.LEFTX, -1) in choices)
        assertTrue(RoleTarget(GamepadRole.LEFTX) !in choices)
        assertEquals(24, choices.count { !it.role.isSystem })
    }

    @Test
    fun pickingItselfRemovesTheRemap() {
        val remaps = Remaps().with(GamepadRole.A, RoleTarget(GamepadRole.B))
        assertEquals(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)), remaps.map)
        assertTrue(remaps.with(GamepadRole.A, RoleTarget(GamepadRole.A)).isEmpty)
    }

    @Test
    fun homeAndBackAreChoicesButNeverRows() {
        val slots = mappingSlots(DOCK_PAD_TRAITS)
        assertTrue(RoleTarget(GamepadRole.SYSTEM_HOME) in remapChoices(slots))
        assertTrue(RoleTarget(GamepadRole.SYSTEM_BACK) in remapChoices(slots))
        assertTrue(remapRows(slots).none { it.isSystem })
        assertTrue(wizardSteps(slots).none { it.role.isSystem })
        assertTrue(identitySources(slots).keys.none { it.isSystem })
    }
}
