package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SystemExtraPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class HookRunnerTest {
    private val shell = RecordingHookShell()
    private lateinit var runner: HookRunner

    @Before
    fun setUp() {
        HookEventLog.clear()
        shell.commands.clear()
        runner =
            HookRunner(
                HookActionCatalog(1, setOf("notify", "setprop", "forceStop")),
                PrivilegedHookShell(shell),
                SystemExtrasRestoreStore(
                    kotlin.io.path
                        .createTempFile()
                        .toFile(),
                ),
                object : HookRunner.Callbacks {
                    override fun postNotification(
                        title: String,
                        text: String,
                    ) {}

                    override fun requestMirrorStop() {}
                },
            )
    }

    @Test
    fun setpropBlockedWhenNotOnPermitList() {
        val device =
            devicePack(
                permitted = setOf("allowed.key"),
                dockHooks = listOf(HookAction("setprop", key = "secret", value = "1")),
            )
        runner.runDockTransition(device, emptyList(), emptySet(), emptySet(), false)
        assertTrue(shell.commands.none { it.contains("setprop") })
    }

    @Test
    fun forceStopOutsideTheEnabledSetDoesNotRun() {
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.other")),
            )
        runner.runDockTransition(device, emptyList(), setOf("com.retroarch"), emptySet(), false)
        assertTrue(shell.commands.none { it.contains("force-stop") })
    }

    @Test
    fun forceStopRunsForAnEnabledPackage() {
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.retroarch")),
            )
        runner.runDockTransition(device, emptyList(), setOf("com.retroarch"), emptySet(), false)
        assertEquals(1, shell.commands.count { it.contains("force-stop") && it.contains("com.retroarch") })
    }

    @Test
    fun forceStopFailureIsLogged() {
        shell.succeedForceStop = false
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.retroarch")),
            )
        runner.runDockTransition(device, emptyList(), setOf("com.retroarch"), emptySet(), false)
        assertTrue(HookEventLog.snapshot().any { it.contains("FAIL forceStop com.retroarch") })
    }

    @Test
    fun emulatorForceStopIsSkippedWhenItsPackageIsNotEnabled() {
        val emulator =
            EmulatorPack(
                id = "ra",
                displayName = "RetroArch",
                packageName = "com.retroarch",
                platforms = "Multi-system",
                restartOnDock = true,
                restartOnUndock = true,
                dockHooks = listOf(HookAction("forceStop", packageName = "@package")),
                undockHooks = listOf(HookAction("forceStop", packageName = "@package")),
            )
        runner.runDockTransition(devicePack(), listOf(emulator), emptySet(), emptySet(), false)
        runner.runUndockTransition(devicePack(), listOf(emulator), emptySet(), emptySet(), false)
        assertTrue(shell.commands.none { it.contains("force-stop") })
    }

    @Test
    fun undockDoesNotRunSystemExtraUndockActions() {
        val extra =
            SystemExtraPack(
                id = "takeover",
                label = "Takeover",
                description = "test",
                dockActions = emptyList(),
                undockActions = listOf(HookAction("setprop", key = "allowed.key", value = "0")),
            )
        val device = devicePack(permitted = setOf("allowed.key")).copy(systemExtras = listOf(extra))
        runner.runUndockTransition(device, emptyList(), emptySet(), setOf("takeover"), true)
        assertTrue(shell.commands.none { it.contains("setprop") })
    }

    @Test
    fun setpropRunsWhenPermitted() {
        val device =
            devicePack(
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
        models = setOf("Test"),
        permittedSetprops = permitted,
        permittedSettings = emptySet(),
        systemExtras = emptyList(),
        dockHooks = dockHooks,
        undockHooks = emptyList(),
    )
}

private class RecordingHookShell : com.odininputmirror.data.MirrorShell {
    val commands = mutableListOf<String>()
    var succeedForceStop = true
    override val isAvailable: Boolean = true

    override fun exec(command: String): Boolean {
        commands.add(command)
        return if (command.contains("force-stop") && !succeedForceStop) false else true
    }

    override fun read(command: String): String = ""

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean = true
}
