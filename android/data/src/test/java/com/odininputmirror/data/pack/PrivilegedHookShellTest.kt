package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.pack.SettingsPermit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivilegedHookShellTest {
    @Test
    fun setpropRefusesKeysOutsidePermitList() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        assertFalse(privileged.setprop("secret", "1", permitted = setOf("allowed.key")))
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun setpropRunsWhenPermitted() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        assertTrue(privileged.setprop("allowed.key", "1", permitted = setOf("allowed.key")))
        assertEquals(1, shell.commands.count { it.startsWith("setprop ") })
    }

    @Test
    fun settingsPutRefusesOutsidePermitList() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        val permit = SettingsPermit("system", "user_rotation")
        assertFalse(privileged.settingsPut(permit, "1", permitted = emptySet()))
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun readSettingsDistinguishesUnsetFromFailed() {
        val unset = RecordingShell(readResult = "null")
        assertEquals(SettingsRead.Unset, PrivilegedHookShell(unset).readSettings(SettingsPermit("system", "k")))

        val failed = RecordingShell(readResult = "")
        assertEquals(SettingsRead.Failed, PrivilegedHookShell(failed).readSettings(SettingsPermit("system", "k")))

        val value = RecordingShell(readResult = "42")
        assertEquals(SettingsRead.Value("42"), PrivilegedHookShell(value).readSettings(SettingsPermit("system", "k")))
    }

    @Test
    fun readSetpropDistinguishesUnsetFromFailed() {
        assertEquals(SetpropRead.Unset, PrivilegedHookShell(RecordingShell(readResult = "v=")).readSetprop("k"))
        assertEquals(SetpropRead.Failed, PrivilegedHookShell(RecordingShell(readResult = "")).readSetprop("k"))
        assertEquals(SetpropRead.Value("1"), PrivilegedHookShell(RecordingShell(readResult = "v=1\n")).readSetprop("k"))
    }

    @Test
    fun forceStopAndLaunchQuotePackageNames() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        privileged.forceStop("org.example.app")
        privileged.launch("org.example.app")
        assertTrue(shell.commands.any { it.contains("'org.example.app'") && it.startsWith("am force-stop") })
        assertTrue(shell.commands.any { it.contains("monkey -p 'org.example.app'") })
    }
}

private class RecordingShell(
    private val readResult: String = "",
) : MirrorShell {
    val commands = mutableListOf<String>()
    override val isAvailable: Boolean = true

    override fun exec(command: String): Boolean {
        commands.add(command)
        return true
    }

    override fun read(command: String): String {
        commands.add(command)
        return readResult
    }

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean = true
}
