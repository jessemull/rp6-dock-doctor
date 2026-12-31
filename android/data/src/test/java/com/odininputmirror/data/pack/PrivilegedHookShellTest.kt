package com.odininputmirror.data.pack

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.pack.SettingsPermit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val unset = RecordingShell(readResult = { "v=null" })
        assertEquals(SettingsRead.Unset, PrivilegedHookShell(unset).readSettings(SettingsPermit("system", "k")))

        val failed = RecordingShell(readResult = { "" })
        assertEquals(SettingsRead.Failed, PrivilegedHookShell(failed).readSettings(SettingsPermit("system", "k")))

        val value = RecordingShell(readResult = { "v=42" })
        assertEquals(SettingsRead.Value("42"), PrivilegedHookShell(value).readSettings(SettingsPermit("system", "k")))
    }

    @Test
    fun aSettingsCommandThatFailsIsAFailedReadNotAnEmptyValue() {
        // Run the real script, with `settings` failing as it does before its service is up.
        fun read(settings: String): SettingsRead {
            val shell =
                RecordingShell(
                    readResult = { script ->
                        ProcessBuilder("/bin/sh", "-c", "settings() { $settings; }; $script")
                            .start()
                            .inputStream
                            .bufferedReader()
                            .readText()
                    },
                )
            return PrivilegedHookShell(shell).readSettings(SettingsPermit("system", "k"))
        }

        assertEquals(SettingsRead.Failed, read("return 1"))
        assertEquals(SettingsRead.Value(""), read("echo"))
        assertEquals(SettingsRead.Value("7"), read("echo 7"))
    }

    @Test
    fun readSetpropDistinguishesUnsetFromFailed() {
        assertEquals(SetpropRead.Unset, PrivilegedHookShell(RecordingShell(readResult = { "v=" })).readSetprop("k"))
        assertEquals(SetpropRead.Failed, PrivilegedHookShell(RecordingShell(readResult = { "" })).readSetprop("k"))
        assertEquals(
            SetpropRead.Value("1"),
            PrivilegedHookShell(RecordingShell(readResult = { "v=1\n" })).readSetprop("k"),
        )
    }

    @Test
    fun forceStopAndLaunchQuotePackageNames() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell) { "$it/.Main" }
        privileged.forceStop("org.example.app")
        privileged.launch("org.example.app")
        assertTrue(shell.commands.any { it.contains("'org.example.app'") && it.startsWith("am force-stop") })
        assertTrue(shell.commands.any { it.startsWith("am start ") && it.contains("-n 'org.example.app/.Main'") })
        // monkey would turn auto-rotate on as it exits.
        assertTrue(shell.commands.none { it.contains("monkey") })
    }
}
