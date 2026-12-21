package com.odininputmirror.data.pack

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SystemExtraPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HookRunnerTest {
    private val shell = RecordingShell()
    private val notified = mutableListOf<String>()
    private lateinit var runner: HookRunner

    @Before
    fun setUp() {
        HookEventLog.clear()
        shell.executed.clear()
        runner =
            HookRunner(
                HookActionCatalog(1, setOf("notify", "setprop", "forceStop", "launch")),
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
                    ) {
                        notified += title
                    }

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
        runner.runDockStart(device, emptyList(), emptySet(), emptySet(), false, realDock = true)
        assertTrue(shell.executed.none { it.contains("setprop") })
    }

    @Test
    fun anExtraWhosePropertyThisFirmwareLacksIsNeverApplied() {
        shell.readResult = { "v=" }
        val fan =
            SystemExtraPack(
                id = "fan",
                label = "Fan",
                description = "",
                dockActions = listOf(HookAction("setprop", key = "persist.vendor.fan.mode", value = "performance")),
                undockActions = emptyList(),
                requiresPresentProp = "persist.vendor.fan.mode",
            )
        val device = devicePack(permitted = setOf("persist.vendor.fan.mode"), extras = listOf(fan))

        runner.runDockStart(device, emptyList(), emptySet(), setOf("fan"), true, realDock = true)

        assertTrue(shell.executed.none { it.contains("setprop") })
        assertTrue(HookEventLog.snapshot().any { it.contains("SKIP systemExtra fan") })
    }

    @Test
    fun aChosenAppIsReopenedRightAfterItIsClosed() {
        val enabled = setOf("com.retroarch")
        runner.runDockStart(devicePack(), listOf(RETROARCH), enabled, emptySet(), false, true, enabled)
        runner.runDockEnd(devicePack(), listOf(RETROARCH), enabled, realUndock = true, relaunchPackages = enabled)

        val forRetroarch = shell.executed.filter { it.contains("com.retroarch") }
        assertEquals(4, forRetroarch.size)
        assertTrue(forRetroarch[0].contains("force-stop") && forRetroarch[1].contains("monkey"))
        assertTrue(forRetroarch[2].contains("force-stop") && forRetroarch[3].contains("monkey"))
    }

    @Test
    fun reopeningNeedsAutoCloseOnForThatApp() {
        val relaunch = setOf("com.retroarch")
        runner.runDockStart(devicePack(), listOf(RETROARCH), emptySet(), emptySet(), false, true, relaunch)
        runner.runDockEnd(devicePack(), listOf(RETROARCH), emptySet(), realUndock = true, relaunchPackages = relaunch)
        assertTrue(shell.executed.none { it.contains("com.retroarch") })
    }

    @Test
    fun turningOffNeverReopensAnApp() {
        val enabled = setOf("com.retroarch")
        runner.runDockEnd(devicePack(), listOf(RETROARCH), enabled, realUndock = false, relaunchPackages = enabled)
        assertTrue(shell.executed.none { it.contains("monkey") })
    }

    @Test
    fun forceStopOutsideTheEnabledSetDoesNotRun() {
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.other")),
            )
        runner.runDockStart(device, emptyList(), setOf("com.retroarch"), emptySet(), false, realDock = true)
        assertTrue(shell.executed.none { it.contains("force-stop") })
    }

    @Test
    fun forceStopRunsForAnEnabledPackage() {
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.retroarch")),
            )
        runner.runDockStart(device, emptyList(), setOf("com.retroarch"), emptySet(), false, realDock = true)
        assertEquals(1, shell.executed.count { it.contains("force-stop") && it.contains("com.retroarch") })
    }

    @Test
    fun forceStopFailureIsLogged() {
        shell.refuse = { it.contains("force-stop") }
        val device =
            devicePack(
                dockHooks = listOf(HookAction("forceStop", packageName = "com.retroarch")),
            )
        runner.runDockStart(device, emptyList(), setOf("com.retroarch"), emptySet(), false, realDock = true)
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
        runner.runDockStart(devicePack(), listOf(emulator), emptySet(), emptySet(), false, realDock = true)
        runner.runDockEnd(devicePack(), listOf(emulator), emptySet(), realUndock = true)
        assertTrue(shell.executed.none { it.contains("force-stop") })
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
        runner.runDockEnd(device, emptyList(), emptySet(), realUndock = true)
        assertTrue(shell.executed.none { it.contains("setprop") })
    }

    @Test
    fun setpropRunsWhenPermitted() {
        val device =
            devicePack(
                permitted = setOf("allowed.key"),
                dockHooks = listOf(HookAction("setprop", key = "allowed.key", value = "1")),
            )
        runner.runDockStart(device, emptyList(), emptySet(), emptySet(), false, realDock = true)
        assertEquals(1, shell.executed.count { it.contains("setprop") && it.contains("allowed.key") })
    }

    @Test
    fun aRealDockClosesEnabledEmulatorsAndNotifies() {
        runner.runDockStart(noticePack(), listOf(RETROARCH), setOf("com.retroarch"), emptySet(), false, realDock = true)

        assertEquals(1, shell.executed.count { it.contains("force-stop") && it.contains("com.retroarch") })
        assertEquals(listOf("docked"), notified)
    }

    @Test
    fun turningOnWhileDockedAppliesExtrasButClosesNothing() {
        val device = noticePack().copy(systemExtras = listOf(TAKEOVER))

        runner.runDockStart(
            device,
            listOf(RETROARCH),
            setOf("com.retroarch"),
            setOf("takeover"),
            true,
            realDock = false,
        )

        assertTrue(shell.executed.none { it.contains("force-stop") })
        assertTrue(shell.executed.any { it.contains("setprop") && it.contains("allowed.key") })
        assertTrue(notified.isEmpty())
    }

    @Test
    fun turningOffWhileDockedRestoresExtrasButClosesNothing() {
        val device = noticePack().copy(systemExtras = listOf(TAKEOVER))
        runner.runDockStart(device, emptyList(), emptySet(), setOf("takeover"), true, realDock = false)
        shell.executed.clear()

        runner.runDockEnd(device, listOf(RETROARCH), setOf("com.retroarch"), realUndock = false)

        assertTrue(shell.executed.none { it.contains("force-stop") })
        assertTrue(shell.executed.any { it.contains("setprop") && it.contains("allowed.key") })
        assertTrue(notified.isEmpty())
    }

    @Test
    fun aRealUndockClosesEnabledEmulatorsAndNotifies() {
        runner.runDockEnd(noticePack(), listOf(RETROARCH), setOf("com.retroarch"), realUndock = true)

        assertEquals(1, shell.executed.count { it.contains("force-stop") && it.contains("com.retroarch") })
        assertEquals(listOf("undocked"), notified)
    }

    private fun noticePack() =
        devicePack(
            permitted = setOf("allowed.key"),
            dockHooks = listOf(HookAction("notify", title = "docked")),
        ).copy(undockHooks = listOf(HookAction("notify", title = "undocked")))

    private fun devicePack(
        permitted: Set<String> = emptySet(),
        dockHooks: List<HookAction> = emptyList(),
        extras: List<SystemExtraPack> = emptyList(),
    ) = DevicePack(
        id = "test",
        displayName = "test",
        models = setOf("Test"),
        permittedSetprops = permitted,
        permittedSettings = emptySet(),
        systemExtras = extras,
        dockHooks = dockHooks,
        undockHooks = emptyList(),
    )

    private companion object {
        val RETROARCH =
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
        val TAKEOVER =
            SystemExtraPack(
                id = "takeover",
                label = "Takeover",
                description = "test",
                dockActions = listOf(HookAction("setprop", key = "allowed.key", value = "1")),
                undockActions = listOf(HookAction("setprop", key = "allowed.key", value = "0")),
            )
    }
}
