package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FacePlacesTest {
    // Face codes plus BTN_C, so the SDL walk is b0 south, b1 east, b2 C, b3 north, b4 west.
    private val layout =
        Layout(
            keys = setOf(0x130, 0x131, 0x132, 0x133, 0x134, 0x136, 0x137),
            axes = emptySet(),
        )

    @Test
    fun nintendoLabelsSitWhereTheDatabasePlacesTheirCodes() {
        // 8BitDo N30 Pro 2: labelled A sends south, labelled B sends east, and the database puts
        // the bottom button on b1 and the top button on b3.
        val mapping = SdlMapping.parseFields(listOf("a:b1", "b:b0", "x:b4", "y:b3"))
        assertEquals(
            mapOf(
                GamepadRole.A to FaceSide.RIGHT,
                GamepadRole.B to FaceSide.BOTTOM,
                GamepadRole.X to FaceSide.TOP,
                GamepadRole.Y to FaceSide.LEFT,
            ),
            faceButtonSides(mapping, layout),
        )
    }

    @Test
    fun positionalCodesPlaceEachNameWhereThatCodeSits() {
        // North sends the X code and west sends the Y code, so those names follow the positions.
        val mapping = SdlMapping.parseFields(listOf("a:b0", "b:b1", "x:b4", "y:b3"))
        assertEquals(positionalFaceSides(), faceButtonSides(mapping, layout))
    }

    @Test
    fun xboxLabelsPlaceXOnTheLeftWhenThatButtonSendsTheXCode() {
        val mapping = SdlMapping.parseFields(listOf("a:b0", "b:b1", "x:b3", "y:b4"))
        assertEquals(
            mapOf(
                GamepadRole.A to FaceSide.BOTTOM,
                GamepadRole.B to FaceSide.RIGHT,
                GamepadRole.X to FaceSide.LEFT,
                GamepadRole.Y to FaceSide.TOP,
            ),
            faceButtonSides(mapping, layout),
        )
    }

    @Test
    fun nintendoScreenNamesFillTheSwappedProfileRoles() {
        val mapping = SdlMapping.parseFields(listOf("a:b1", "b:b0", "x:b4", "y:b3"))
        val link = faceLink(mapping, layout)
        assertEquals(GamepadRole.B, link.profileRole(GamepadRole.A))
        assertEquals(GamepadRole.A, link.profileRole(GamepadRole.B))
        assertEquals(GamepadRole.Y, link.profileRole(GamepadRole.X))
        assertEquals(GamepadRole.X, link.profileRole(GamepadRole.Y))
        assertEquals(GamepadRole.B, link.screenOf(GamepadRole.A))
        // Pressing the east button is B on the screen, even though that press plays as A.
        assertEquals(GamepadRole.B, faceScreenRole(0x131))
        val shown = link.screenRemaps(Remaps())
        assertEquals(RoleTarget(GamepadRole.A), shown.targetOf(GamepadRole.A))
        val saved = link.profileRemaps(Remaps().with(GamepadRole.A, RoleTarget(GamepadRole.B)))
        assertEquals(RoleTarget(GamepadRole.A), saved.targetOf(GamepadRole.B))
    }

    @Test
    fun anIncompleteMappingPlacesNothing() {
        val mapping = SdlMapping.parseFields(listOf("a:b0", "b:b1"))
        assertTrue(faceButtonSides(mapping, layout).isEmpty())
    }
}
