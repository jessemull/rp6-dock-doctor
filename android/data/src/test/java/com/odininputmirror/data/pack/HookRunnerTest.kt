package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HookRunnerTest {
    private val shell = RecordingHookShell()
    private lateinit var runner: HookRunner

    @Before
    fun setUp() {
        HookEventLog.clear()
        shell.commands.clear()
        runner = HookRunner(
            HookActionCatalog(1, setOf("notify", "setprop", "forceStop")),
            PrivilegedHookShell(shell),
            object : HookRunner.Callbacks {
                override fun postNotification(title: String, text: String) {}
                override fun requestMirrorStart() {}
                override fun requestMirrorStop() {}
            },
        )
    }

    @Test
    fun setpropBlockedWhenNotOnPermitList() {
        val device = devicePack(
            permitted = setOf("allowed.key"),
            dockHooks = listOf(HookAction("setprop", key = "secret", value = "1")),
        )
        runner.runDockTransition(device, emptyList(), emptySet(), emptySet(), false)
        assertTrue(shell.commands.none { it.contains("setprop") })
    }

    @Test
    fun setpropRunsWhenPermitted() {
        val device = devicePack(
            permitted = setOf("allowed.key"),
            dockHooks = listOf(HookAction("setprop", key = "allowed.key", value = "1")),
        )
        runner.runDockTransition(device, emptyList(), emptySet(), emptySet(), false)
        assertEquals(1, shell.commands.count { it.contains("setprop") && it.contains("allowed.key") })
    }

    private fun devicePack(
        permitted: Set<String> = emptySet(),
        dockHooks: List<HookAction> = emptyList(),
    ) = DevicePack(
        id = "test",
        displayName = "test",
        vendorId = 1,
        builtInProductId = 2,
        permittedSetprops = permitted,
        permittedSettings = emptySet(),
        systemExtras = emptyList(),
        dockHooks = dockHooks,
        undockHooks = emptyList(),
    )
}

private class RecordingHookShell : com.odininputmirror.data.MirrorShell {
    val commands = mutableListOf<String>()
    override val isAvailable: Boolean = true
    override fun exec(command: String): Boolean {
        commands.add(command)
        return true
    }

    override fun read(command: String): String = ""
    override fun launchDaemon(command: String): Boolean = true
}