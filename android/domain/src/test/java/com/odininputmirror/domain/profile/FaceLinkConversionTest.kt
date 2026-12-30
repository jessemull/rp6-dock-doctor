package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FaceLinkConversionTest {
    // The button the screen calls A fills profile role B, and the other way round.
    private val link =
        FaceLink(profileOf = mapOf(GamepadRole.A to GamepadRole.B, GamepadRole.B to GamepadRole.A))

    @Test
    fun targetsAndProfilesAreRenamedAtTheEdge() {
        assertEquals(RoleTarget(GamepadRole.B), link.profileOf(RoleTarget(GamepadRole.A)))
        assertEquals(RoleTarget(GamepadRole.A), link.screenOf(RoleTarget(GamepadRole.B)))
        val shown = SdlMapping(mapOf(GamepadRole.A to SdlSource.Button(0)))
        val saved = link.profileMapping(shown)
        assertEquals(mapOf(GamepadRole.B to SdlSource.Button(0)), saved.entries)
        assertEquals(shown, link.screenMapping(saved))
    }

    @Test
    fun aPadThatNeedsNoConversionIsLeftAlone() {
        val mapping = SdlMapping(mapOf(GamepadRole.A to SdlSource.Button(0)))

        assertSame(mapping, FaceLink.NONE.profileMapping(mapping))
        assertSame(mapping, FaceLink.NONE.screenMapping(mapping))
    }
}
