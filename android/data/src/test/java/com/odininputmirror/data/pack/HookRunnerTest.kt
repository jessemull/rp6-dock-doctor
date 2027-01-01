package com.odininputmirror.data.pack

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.data.fixtures.answerEach
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SystemExtraPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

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
                HookActionCatalog(1, setOf("notify", "setprop", "settings", "forceStop", "launch", "mirror.stop")),
                PrivilegedHookShell(shell) { "$it/.Main" },
                SystemExtrasRestoreStore(
                    kotlin.io.path
                        .createTempFile()
                        .toFile(),
                ),
                object : HookRunner.Callbacks {
                    override fun postNotification(notice: HookAction) {
                        notified += checkNotNull(notice.title)
                    }

                    override fun requestMirrorStop() = Unit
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
    fun anExtraWhoseBaselineCannotBeSavedWritesNothing() {
        shell.readResult = { "v=0" }
        val unwritable =
            File(
                kotlin.io.path
                    .createTempDirectory()
                    .toFile(),
                "gone/baselines.json",
            )
        val subject =
            HookRunner(
                HookActionCatalog(1, setOf("setprop")),
                PrivilegedHookShell(shell) { "$it/.Main" },
                SystemExtrasRestoreStore(unwritable),
                object : HookRunner.Callbacks {
                    override fun postNotification(notice: HookAction) = Unit

                    override fun requestMirrorStop() = Unit
                },
            )
        val extra =
            SystemExtraPack(
                id = "takeover",
                label = "Takeover",
                description = "",
                dockActions = listOf(HookAction("setprop", key = "a.key", value = "1")),
                undockActions = emptyList(),
            )
        val device = devicePack(permitted = setOf("a.key"), extras = listOf(extra))

        subject.runDockStart(device, emptyList(), emptySet(), setOf("takeover"), true, realDock = true)

        assertTrue(shell.executed.none { it.startsWith("setprop") })
        assertTrue(HookEventLog.snapshot().any { it.contains("could not be read or saved") })
    }

    @Test
    fun everyExtraIsAppliedWithOneReadAndOneWrite() {
        shell.readResult = { answerEach(it) { "v=0" } }
        val second =
            TAKEOVER.copy(id = "second", dockActions = listOf(HookAction("setprop", key = "b.key", value = "2")))
        val device = devicePack(permitted = setOf("allowed.key", "b.key"), extras = listOf(TAKEOVER, second))

        runner.runDockStart(device, emptyList(), emptySet(), setOf("takeover", "second"), true, realDock = true)

        assertEquals(1, shell.reads.size)
        assertEquals(listOf("setprop 'allowed.key' '1'; setprop 'b.key' '2'"), shell.executed)
        assertEquals(listOf("setprop allowed.key", "setprop b.key"), logged())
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
    fun theAppOnScreenIsClosedAtTheEdgeAndReopenedWhenAsked() {
        shell.readResult = { ON_SCREEN_RETROARCH }
        val enabled = setOf(RETROARCH)
        runner.runDockStart(devicePack(), listOf(RETROARCH), enabled, emptySet(), false, realDock = true)
        assertTrue(shell.executed.none { it.contains("am start") })
        runner.reopenClosedApp()
        runner.runDockEnd(devicePack(), listOf(RETROARCH), enabled, realUndock = true)
        runner.reopenClosedApp()

        val forRetroarch = shell.executed.filter { it.contains(RETROARCH) }
        assertEquals(4, forRetroarch.size)
        assertTrue(forRetroarch[0].contains("force-stop") && forRetroarch[1].contains("am start"))
        assertTrue(forRetroarch[2].contains("force-stop") && forRetroarch[3].contains("am start"))
    }

    @Test
    fun anAppInTheBackgroundIsClosedButNotReopened() {
        shell.readResult = { ON_SCREEN_RETROARCH }
        val enabled = setOf(RETROARCH, "org.ppsspp.ppsspp")
        runner.runDockStart(devicePack(), listOf(RETROARCH, "org.ppsspp.ppsspp"), enabled, emptySet(), false, true)

        val forPpsspp = shell.executed.filter { it.contains("org.ppsspp.ppsspp") }
        assertEquals(1, forPpsspp.size)
        assertTrue(forPpsspp.single().contains("force-stop"))
    }

    @Test
    fun anUnreadableScreenOnlyCloses() {
        runner.runDockStart(devicePack(), listOf(RETROARCH), setOf(RETROARCH), emptySet(), false, realDock = true)
        assertTrue(shell.executed.none { it.contains("am start") })
        assertEquals(1, shell.executed.count { it.contains("force-stop") })
    }

    @Test
    fun anAppNotAddedIsNeverTouched() {
        shell.readResult = { ON_SCREEN_RETROARCH }
        runner.runDockStart(devicePack(), listOf(RETROARCH), emptySet(), emptySet(), false, realDock = true)
        runner.runDockEnd(devicePack(), listOf(RETROARCH), emptySet(), realUndock = true)
        assertTrue(shell.executed.none { it.contains(RETROARCH) })
    }

    @Test
    fun anAddedAppNoLongerOfferedIsNeverTouched() {
        runner.runDockStart(devicePack(), emptyList(), setOf(RETROARCH), emptySet(), false, realDock = true)
        assertTrue(shell.executed.none { it.contains(RETROARCH) })
    }

    @Test
    fun turningOffNeverClosesOrReopensAnApp() {
        shell.readResult = { ON_SCREEN_RETROARCH }
        runner.runDockEnd(devicePack(), listOf(RETROARCH), setOf(RETROARCH), realUndock = false)
        assertTrue(shell.executed.none { it.contains(RETROARCH) })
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
        shell.readResult = { "v=0" }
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
        shell.readResult = { "v=0" }
        val device = noticePack().copy(systemExtras = listOf(TAKEOVER))
        runner.runDockStart(device, emptyList(), emptySet(), setOf("takeover"), true, realDock = false)
        shell.executed.clear()

        runner.runDockEnd(device, listOf(RETROARCH), setOf("com.retroarch"), realUndock = false)

        assertTrue(shell.executed.none { it.contains("force-stop") })
        assertTrue(shell.executed.any { it.contains("setprop") && it.contains("allowed.key") })
        assertTrue(notified.isEmpty())
    }

    @Test
    fun aPermittedSettingsWriteRuns() {
        val device =
            devicePack(
                dockHooks =
                    listOf(HookAction("settings", namespace = "system", key = "user_rotation", value = "1")),
            ).copy(
                permittedSettings =
                    setOf(
                        com.odininputmirror.domain.pack
                            .SettingsPermit("system", "user_rotation"),
                    ),
            )
        runner.runDockStart(device, emptyList(), emptySet(), emptySet(), false, realDock = true)
        assertEquals(1, shell.executed.count { it.contains("settings put") && it.contains("user_rotation") })
    }

    @Test
    fun mirrorStopAsksTheSupervisorToStop() {
        var stops = 0
        runner =
            HookRunner(
                HookActionCatalog(1, setOf("mirror.stop")),
                PrivilegedHookShell(shell) { "$it/.Main" },
                SystemExtrasRestoreStore(
                    kotlin.io.path
                        .createTempFile()
                        .toFile(),
                ),
                object : HookRunner.Callbacks {
                    override fun postNotification(notice: HookAction) = Unit

                    override fun requestMirrorStop() {
                        stops++
                    }
                },
            )
        runner.runDockStart(
            devicePack(dockHooks = listOf(HookAction("mirror.stop"))),
            emptyList(),
            emptySet(),
            emptySet(),
            false,
            realDock = true,
        )
        assertEquals(1, stops)
    }

    @Test
    fun anUnknownActionTypeIsSkipped() {
        runner.runDockStart(
            devicePack(dockHooks = listOf(HookAction("reboot"))),
            emptyList(),
            emptySet(),
            emptySet(),
            false,
            realDock = true,
        )
        assertTrue(shell.executed.isEmpty())
        assertTrue(HookEventLog.snapshot().any { it.contains("SKIP unknown type reboot") })
    }

    @Test
    fun aRealUndockClosesEnabledEmulatorsAndNotifies() {
        runner.runDockEnd(noticePack(), listOf(RETROARCH), setOf("com.retroarch"), realUndock = true)

        assertEquals(1, shell.executed.count { it.contains("force-stop") && it.contains("com.retroarch") })
        assertEquals(listOf("undocked"), notified)
    }

    @Test
    fun aPermittedWriteThatPServerDropsIsReportedAsNotDelivered() {
        shell.deliver = false
        val device =
            devicePack(
                permitted = setOf("allowed.key"),
                dockHooks = listOf(HookAction("setprop", key = "allowed.key", value = "1")),
            )

        runner.runDockStart(device, emptyList(), emptySet(), emptySet(), false, realDock = true)

        assertTrue(HookEventLog.snapshot().any { it.contains("FAIL setprop allowed.key not delivered") })
        assertTrue(HookEventLog.snapshot().none { it.contains("not permitted") })
    }

    @Test
    fun extrasStayUntouchedWhileTheMasterSwitchIsOff() {
        val device = noticePack().copy(systemExtras = listOf(TAKEOVER))

        runner.runDockStart(device, emptyList(), emptySet(), setOf("takeover"), false, realDock = true)

        assertTrue(shell.executed.none { it.contains("setprop") })
    }

    @Test
    fun aNoticeWithoutATitleIsNotPosted() {
        dockWith(HookAction("notify", text = "words"))
        assertTrue(notified.isEmpty())
        assertTrue(HookEventLog.snapshot().isEmpty())
    }

    @Test
    fun aNoticeIsLoggedByItsTextKeyOrElseItsTitle() {
        dockWith(
            HookAction("notify", title = "docked", titleKey = "docked_title", textKey = "docked_text"),
            HookAction("notify", title = "docked", titleKey = "docked_title"),
            HookAction("notify", title = "docked"),
        )
        assertEquals(3, notified.size)
        assertEquals(listOf("notify: docked_text", "notify: docked_title", "notify: docked"), logged())
    }

    @Test
    fun anActionMissingWhatItNeedsDoesNothing() {
        dockWith(
            HookAction("forceStop"),
            HookAction("launch"),
            // A device hook runs for no app, so there is no package for this to stand for.
            HookAction("forceStop", packageName = "@package"),
            HookAction("setprop", value = "1"),
            HookAction("setprop", key = "allowed.key"),
            HookAction("settings", key = "user_rotation", value = "1"),
            HookAction("settings", namespace = "system", value = "1"),
            HookAction("settings", namespace = "system", key = "user_rotation"),
        )
        assertTrue(shell.executed.isEmpty())
        assertTrue(HookEventLog.snapshot().isEmpty())
    }

    @Test
    fun launchRunsOnlyForAnEnabledPackageAndSaysWhenItFails() {
        val hooks =
            arrayOf(HookAction("launch", packageName = "com.other"), HookAction("launch", packageName = RETROARCH))
        dockWith(*hooks)
        assertEquals(1, shell.executed.size)
        assertTrue(shell.executed.single().contains("com.retroarch/.Main"))
        assertEquals(listOf("SKIP launch not permitted: com.other", "launch com.retroarch"), logged())

        HookEventLog.clear()
        shell.deliver = false
        dockWith(*hooks)
        assertEquals(listOf("SKIP launch not permitted: com.other", "FAIL launch com.retroarch"), logged())
    }

    @Test
    fun aSettingsWriteIsSkippedWhenNotPermittedAndReportedWhenNotDelivered() {
        dockWith(HookAction("settings", namespace = "global", key = "user_rotation", value = "1"))
        assertTrue(shell.executed.isEmpty())
        assertEquals(listOf("SKIP settings not permitted: global/user_rotation"), logged())

        HookEventLog.clear()
        shell.deliver = false
        dockWith(HookAction("settings", namespace = "system", key = "user_rotation", value = "1"))
        assertEquals(listOf("FAIL settings system/user_rotation not delivered"), logged())
    }

    @Test
    fun everyActionThatRanOrWasNotPermittedIsLogged() {
        dockWith(
            HookAction("mirror.stop"),
            HookAction("forceStop", packageName = RETROARCH),
            HookAction("forceStop", packageName = "com.other"),
            HookAction("setprop", key = "allowed.key", value = "1"),
            HookAction("setprop", key = "secret", value = "1"),
            HookAction("settings", namespace = "system", key = "user_rotation", value = "1"),
        )
        assertEquals(
            listOf(
                "mirror.stop",
                "forceStop com.retroarch",
                "SKIP forceStop not permitted: com.other",
                "setprop allowed.key",
                "SKIP setprop not permitted: secret",
                "settings system/user_rotation",
            ),
            logged(),
        )
    }

    @Test
    fun anActionThatThrowsIsLoggedAndTheRestStillRun() {
        shell.onExec = { if ("force-stop" in it) error("no shell") }
        dockWith(
            HookAction("forceStop", packageName = RETROARCH),
            HookAction("setprop", key = "allowed.key", value = "1"),
        )
        assertEquals(listOf("FAIL forceStop: no shell", "setprop allowed.key"), logged())
    }

    @Test
    fun aCatalogTypeThisVersionDoesNotRunIsSkipped() {
        runner =
            HookRunner(
                HookActionCatalog(1, setOf("reboot")),
                PrivilegedHookShell(shell) { "$it/.Main" },
                SystemExtrasRestoreStore(
                    kotlin.io.path
                        .createTempFile()
                        .toFile(),
                ),
                object : HookRunner.Callbacks {
                    override fun postNotification(notice: HookAction) = Unit

                    override fun requestMirrorStop() = Unit
                },
            )
        dockWith(HookAction("reboot"))
        assertTrue(shell.executed.isEmpty())
        assertEquals(listOf("SKIP unimplemented reboot"), logged())
    }

    private fun dockWith(vararg hooks: HookAction) {
        val device =
            devicePack(permitted = setOf("allowed.key"), dockHooks = hooks.toList()).copy(
                permittedSettings =
                    setOf(
                        com.odininputmirror.domain.pack
                            .SettingsPermit("system", "user_rotation"),
                    ),
            )
        runner.runDockStart(device, emptyList(), setOf(RETROARCH), emptySet(), false, realDock = true)
    }

    // Without the time each line starts with.
    private fun logged() = HookEventLog.snapshot().map { it.split(' ', limit = 3)[2] }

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
        const val RETROARCH = "com.retroarch"
        const val ON_SCREEN_RETROARCH =
            "  ResumedActivity: ActivityRecord{e4ec43f u0 com.retroarch/.MainMenuActivity t597}"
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
