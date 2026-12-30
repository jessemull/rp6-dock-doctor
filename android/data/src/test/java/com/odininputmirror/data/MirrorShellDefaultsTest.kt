package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class MirrorShellDefaultsTest {
    @Test
    fun theStandInShellDeliversNothing() {
        assertEquals(PrivilegedServiceStatus.Absent, UnavailableShell.status)
        assertFalse(UnavailableShell.exec("true"))
        assertFalse(UnavailableShell.launchDaemon("true", File("daemon")))
        assertEquals("", UnavailableShell.readFirstLine("true"))
    }

    @Test
    fun aBackendThatOnlyReadsGivesItsFirstLineAndItsStatus() {
        val shell = RecordingShell { "CLEAR\nrest" }

        assertEquals("CLEAR", shell.readFirstLine("check"))
        assertEquals(PrivilegedServiceStatus.Available, shell.status)
        shell.available = false
        assertEquals(PrivilegedServiceStatus.Absent, shell.status)
    }
}
