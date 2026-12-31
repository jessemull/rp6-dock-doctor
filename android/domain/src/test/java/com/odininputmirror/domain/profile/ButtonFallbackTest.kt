package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonFallbackTest {
    // A target with no slots at all, so only the evdev code's own meaning is left.
    private val meaning = ControllerMeaning(ControllerMapping(), emptySet(), emptySet(), emptyList())

    @Test
    fun dpadAndTriggerKeysKeepTheirMeaningWithoutATargetSlot() {
        val expected =
            mapOf(
                0x220 to GamepadRole.DPUP,
                0x221 to GamepadRole.DPDOWN,
                0x222 to GamepadRole.DPLEFT,
                0x223 to GamepadRole.DPRIGHT,
                0x138 to GamepadRole.LEFTTRIGGER,
                0x139 to GamepadRole.RIGHTTRIGGER,
            )

        expected.forEach { (code, role) -> assertEquals(role, meaning.roleOfButton(code)) }
        assertNull(meaning.roleOfButton(0x130))
    }

    @Test
    fun anEventThatIsNeitherKeyNorAxisChangesNoRole() {
        assertEquals(emptyList<RoleChange>(), meaning.roles().changes(PadEvent(0x00, 0, 0)))
    }

    @Test
    fun aPadsOwnHomeButtonIsNoControlOfItsOwn() {
        val target = com.odininputmirror.domain.model.DOCK_PAD_TRAITS
        val slots =
            com.odininputmirror.domain.model
                .mappingSlots(target)
        assertTrue(slots.any { it.role == GamepadRole.SYSTEM_HOME })
        val meaning = ControllerMeaning(ControllerMapping(), target.axes, target.axes, slots)

        for (home in listOf(0xac, 0x9e)) {
            assertEquals(null, meaning.roleOfButton(home))
            assertEquals(emptyList<RoleChange>(), meaning.roles().changes(PadEvent(0x01, home, 1)))
        }
    }
}
