package com.odininputmirror.data

import android.view.Display
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidDisplayDockStateRepositoryTest {
    @Test
    fun onlyAnExternalDisplayThatIsNotOffCountsAsDocked() {
        assertTrue(isExternalDisplayOn(2, Display.STATE_ON))
        assertTrue(isExternalDisplayOn(2, Display.STATE_UNKNOWN))
        assertFalse(isExternalDisplayOn(2, Display.STATE_OFF))
        assertFalse(isExternalDisplayOn(Display.DEFAULT_DISPLAY, Display.STATE_ON))
    }
}
