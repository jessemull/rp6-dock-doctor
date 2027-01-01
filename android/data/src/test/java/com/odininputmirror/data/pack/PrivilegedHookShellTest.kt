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
        assertFalse(privileged.write(listOf(ALLOWED, DeviceWrite.Setprop("secret", "1")), setOf(ALLOWED.target)))
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun setpropRunsWhenPermitted() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        assertTrue(privileged.write(listOf(ALLOWED), setOf(ALLOWED.target)))
        assertEquals(listOf("setprop 'allowed.key' '1'"), shell.commands)
    }

    @Test
    fun settingsPutRefusesOutsidePermitList() {
        val shell = RecordingShell()
        val privileged = PrivilegedHookShell(shell)
        val permit = SettingsPermit("system", "user_rotation")
        assertFalse(privileged.write(listOf(DeviceWrite.Settings(permit, "1")), permitted = emptySet()))
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun readSettingsDistinguishesUnsetFromFailed() {
        val unset = RecordingShell(readResult = { "v=null" })
        assertEquals(KeyRead.Unset, PrivilegedHookShell(unset).read(SETTING))

        val failed = RecordingShell(readResult = { "" })
        assertEquals(KeyRead.Failed, PrivilegedHookShell(failed).read(SETTING))

        val value = RecordingShell(readResult = { "v=42" })
        assertEquals(KeyRead.Value("42"), PrivilegedHookShell(value).read(SETTING))
    }

    @Test
    fun aSettingsCommandThatFailsIsAFailedReadNotAnEmptyValue() {
        // Run the real script, with `settings` failing as it does before its service is up.
        fun read(settings: String): KeyRead {
            val shell =
                RecordingShell(readResult = { runReal("settings() { $settings; }; $it") })
            return PrivilegedHookShell(shell).read(SETTING)
        }

        assertEquals(KeyRead.Failed, read("return 1"))
        assertEquals(KeyRead.Value(""), read("echo"))
        assertEquals(KeyRead.Value("7"), read("echo 7"))
    }

    @Test
    fun manyKeysAreReadWithOneCommandAndOneThatFailsIsAskedForAgain() {
        // The real script again: one setting fails, one is unset, and one value has a line of its own.
        val functions =
            "settings() { case \"\$3\" in k) echo 7;; unset) echo null;; " +
                "lines) printf 'a\\nb\\n';; *) return 1;; esac; }; " +
                "getprop() { [ \"\$1\" = on ] && echo 1; }; "
        val shell = RecordingShell(readResult = { runReal(functions + it) })
        val lines = DeviceKey.Setting(SettingsPermit("system", "lines"))
        val unset = DeviceKey.Setting(SettingsPermit("system", "unset"))
        val broken = DeviceKey.Setting(SettingsPermit("system", "broken"))
        val on = DeviceKey.Prop("on")
        val off = DeviceKey.Prop("off")

        val held = PrivilegedHookShell(shell).readAll(setOf(SETTING, broken, lines, unset, on, off))

        assertEquals(
            mapOf(
                SETTING to KeyRead.Value("7"),
                broken to KeyRead.Failed,
                lines to KeyRead.Value("a\nb"),
                unset to KeyRead.Unset,
                on to KeyRead.Value("1"),
                off to KeyRead.Unset,
            ),
            held,
        )
        assertEquals(2, shell.reads.size)
    }

    @Test
    fun anAnswerCutShortIsReadAgainNotTrusted() {
        val shell =
            RecordingShell(readResult = { if ("read 0" in it) "=read 0=\nv=7\n=read 1=\nv=lan" else "v=landscape" })
        val other = DeviceKey.Prop("other")

        val held = PrivilegedHookShell(shell).readAll(setOf(SETTING, other))

        assertEquals(mapOf(SETTING to KeyRead.Value("7"), other to KeyRead.Value("landscape")), held)
    }

    @Test
    fun readSetpropDistinguishesUnsetFromFailed() {
        assertEquals(
            KeyRead.Unset,
            PrivilegedHookShell(RecordingShell(readResult = { "v=" })).read(DeviceKey.Prop("k")),
        )
        assertEquals(KeyRead.Failed, PrivilegedHookShell(RecordingShell(readResult = { "" })).read(DeviceKey.Prop("k")))
        assertEquals(
            KeyRead.Value("1"),
            PrivilegedHookShell(RecordingShell(readResult = { "v=1\n" })).read(DeviceKey.Prop("k")),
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

    private fun runReal(script: String): String =
        ProcessBuilder("/bin/sh", "-c", script)
            .start()
            .inputStream
            .bufferedReader()
            .readText()

    private companion object {
        val ALLOWED = DeviceWrite.Setprop("allowed.key", "1")
        val SETTING = DeviceKey.Setting(SettingsPermit("system", "k"))
    }
}
