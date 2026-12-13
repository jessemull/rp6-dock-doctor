package com.odininputmirror.data.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DolphinGcpadWriterTest {
    @Test
    fun patchReplacesDeviceLinesPerPort() {
        val input = """
            [GCPad1]
            Device=Old1
            [GCPad2]
            Device=Old2
        """.trimIndent()
        val out = EmulatorConfigWriters(MirrorShellFake()).patchDolphinGcpadIni(
            input,
            mapOf(1 to "Android/0/Retroid Pocket Controller", 2 to "Android/1/Dock Pad 2"),
        )
        assertTrue(out.contains("[GCPad1]\nDevice=Android/0/Retroid Pocket Controller"))
        assertTrue(out.contains("[GCPad2]\nDevice=Android/1/Dock Pad 2"))
    }
}

private class MirrorShellFake : com.odininputmirror.data.MirrorShell {
    override val isAvailable: Boolean = false
    override fun exec(command: String): Boolean = false
    override fun read(command: String): String = ""
    override fun launchDaemon(command: String): Boolean = false
}