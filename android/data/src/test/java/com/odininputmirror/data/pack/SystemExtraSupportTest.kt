package com.odininputmirror.data.pack

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.pack.SystemExtraPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemExtraSupportTest {
    private val fan = extra("fan", requires = "persist.vendor.fan.mode")
    private val landscape = extra("landscape", requires = null)

    @Test
    fun anExtraWhosePropertyIsUnsetIsHiddenAndAskedOnce() {
        val shell = RecordingShell { "v=" }
        val support = SystemExtraSupport(shell)

        assertEquals(listOf(landscape), support.supported(listOf(fan, landscape)))
        assertFalse(support.isSupported(fan))
        assertEquals(1, shell.reads.size)
    }

    @Test
    fun anExtraWhosePropertyIsSetIsShown() {
        val support = SystemExtraSupport(RecordingShell { "v=balance" })
        assertTrue(support.isSupported(fan))
    }

    @Test
    fun aFailedReadShowsTheExtraAndAsksAgain() {
        val shell = RecordingShell { "" }
        val support = SystemExtraSupport(shell)

        assertTrue(support.isSupported(fan))
        assertTrue(support.isSupported(fan))
        assertEquals(2, shell.reads.size)
    }

    @Test
    fun anExtraWithNoRequirementNeverReachesPServer() {
        val shell = RecordingShell()
        assertTrue(SystemExtraSupport(shell).isSupported(landscape))
        assertTrue(shell.reads.isEmpty())
    }

    private fun extra(
        id: String,
        requires: String?,
    ) = SystemExtraPack(id, id, "", emptyList(), emptyList(), requiresPresentProp = requires)
}
