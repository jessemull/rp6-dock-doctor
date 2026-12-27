package com.odininputmirror.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomizedProfileTest {
    @Test
    fun onlyAProfileInForceOrARemapCountsAsCustom() {
        val swap = Remaps.swapFaceButtons()
        assertEquals(true, isCustomized(ProfileSource.User, Remaps()))
        assertEquals(true, isCustomized(ProfileSource.Firmware, swap))
        // A saved profile that cannot apply here is not what the pad is doing: no CUSTOM badge.
        assertEquals(false, isCustomized(ProfileSource.Firmware, Remaps()))
        assertEquals(false, isCustomized(ProfileSource.StaleUser, Remaps()))
        assertEquals(false, isCustomized(null, Remaps()))
    }
}
