package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.remapsFromFreshPresses
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenFacesTest {
    private val traits = com.odininputmirror.domain.model.DOCK_PAD_TRAITS

    // A pad whose bottom button sends 0x131 and right one 0x130: the letters are the wrong way round.
    private val swapped =
        ControllerMapping(
            listOf(
                Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                Binding(ControlRef.button(0x130), ControlRef.button(0x131)),
            ),
        )

    private fun meaning(userProfile: Boolean) =
        ControllerMeaning(swapped, traits.axes, traits.axes, mappingSlots(traits), userProfile)

    @Test
    fun aUserProfileSaysWhatAPressIsBeforeItsCodesName() {
        assertEquals(GamepadRole.A, screenButtonRole(0x131, meaning(userProfile = true), FaceLink.NONE))
        assertEquals(GamepadRole.B, screenButtonRole(0x131, meaning(userProfile = false), FaceLink.NONE))
        assertEquals(GamepadRole.B, screenButtonRole(0x131, null, FaceLink.NONE))
    }

    @Test
    fun mappingTheSamePressesAgainChangesNothing() {
        val meaning = meaning(userProfile = true)
        val presses =
            listOf(
                RoleTarget(GamepadRole.A) to CaptureResult.Button(0x131),
                RoleTarget(GamepadRole.B) to CaptureResult.Button(0x130),
            )

        val saved =
            remapsFromFreshPresses(
                presses,
                { screenButtonTarget((it as CaptureResult.Button).code, meaning, FaceLink.NONE) },
                Remaps(),
            )

        assertEquals(Remaps(), saved)
    }
}
