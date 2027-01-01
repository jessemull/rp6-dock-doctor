package com.odininputmirror.data

import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.usecase.ResetProductUseCase
import com.odininputmirror.domain.usecase.TurnOffUseCase
import com.odininputmirror.domain.usecase.UndoSystemChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The real graph on a device without the privileged service, as on unsupported hardware. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InputMirrorGraphWiringTest {
    private val context = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, forceDockMode = false)
    private val pad = MappingKey.of(0x2dc8, 0x301b)

    @Test
    fun aDeviceWithoutTheServiceSaysSo() {
        assertFalse(graph.isSupportedDevice)
        assertEquals(PrivilegedServiceStatus.Absent, graph.privilegedStatus)
    }

    @Test
    fun aPadThatCannotBeReadIsForwardedUntouched() {
        assertEquals(ControllerMapping(), graph.bindingsFor(pad, NO_NODE))
        assertEquals(ControllerMapping(), graph.dockPadBindingsFor(pad, NO_NODE))
        assertNull(graph.meaningFor(pad, NO_NODE, player = 1))
        assertNull(graph.meaningFor(pad, NO_NODE, player = 2, withRemaps = true))
        assertEquals(FaceLink.NONE, graph.readPad(pad, NO_NODE, player = 1).faceLink)
        graph.forgetResolvedProfiles()
        assertNull(graph.profileSource(pad))
    }

    @Test
    fun turnOffSwitchesTheAppOffAndSaysWhyNothingCouldBeRestored() {
        val report = graph.turnOff()

        assertEquals(PrivilegedServiceStatus.Absent, report.unavailable)
        assertFalse(report.ok)
        assertFalse(graph.settingsRepository.getSettings().masterEnabled)
    }

    @Test
    fun resetKeepsSettingsWhenNothingCouldBeUndone() {
        graph.settingsRepository.setConnectDebounceMs(1_234)

        val result = graph.resetProduct()

        assertEquals(
            PrivilegedResult.Failed(PrivilegedError.ServiceUnavailable(PrivilegedServiceStatus.Absent)),
            result,
        )
        assertEquals(1_234L, graph.settingsRepository.getSettings().connectDebounceMs)
    }

    @Test
    fun resetForgetsTheControllerNamesAndPairings() {
        graph.padNames.set("uniq/aa", "Blue Xbox")
        graph.seenPads.noteBonded(setOf("AA:BB:CC:00:00:01"))
        // Nothing can be undone without the service, so that part is stood in for.
        val turnOff =
            TurnOffUseCase(
                graph.daemonLock,
                graph.settingsRepository,
                UndoSystemChanges(
                    serviceStatus = { PrivilegedServiceStatus.Available },
                    stopDaemon = { true },
                    healHiddenNodes = { true },
                    restoreExtras = { UndoSystemChanges.ExtrasOutcome.NothingSaved },
                    finishBluetooth = { UndoSystemChanges.BluetoothOutcome.NothingPending },
                ),
            )
        ResetProductUseCase::class.java
            .getDeclaredField("turnOff")
            .apply { isAccessible = true }
            .set(graph.resetProduct, turnOff)

        assertEquals(PrivilegedResult.Ok(Unit), graph.resetProduct())

        assertTrue(graph.padNames.all().isEmpty())
        assertTrue(graph.seenPads.everBonded().isEmpty())
    }

    @Test
    fun aRestoredBackupIsToldToTheListenersAndDropsResolvedProfiles() {
        graph.padNames.set("uniq/aa", "Blue Xbox")
        graph.settingsRepository.setConnectDebounceMs(1_234)
        val file = graph.backup.export()
        graph.padNames.set("uniq/aa", "Later")
        graph.settingsRepository.setConnectDebounceMs(300)
        resolved()[pad] = ProfileSource.User
        val heard = mutableListOf<Map<String, String>>()
        graph.padNames.addListener { heard += graph.padNames.all() }

        graph.restoreBackup(graph.backup.check(file))

        assertEquals(listOf(mapOf("uniq/aa" to "Blue Xbox")), heard)
        assertEquals(1_234L, graph.settingsRepository.getSettings().connectDebounceMs)
        assertNull(graph.profileSource(pad))
    }

    // What a push resolved, which needs a controller that can be read.
    @Suppress("UNCHECKED_CAST")
    private fun resolved(): MutableMap<MappingKey, ProfileSource> {
        val profiles =
            InputMirrorGraph::class.java
                .getDeclaredField("controllerProfiles")
                .apply { isAccessible = true }
                .get(graph)
        return ControllerProfiles::class.java
            .getDeclaredField("lastSources")
            .apply { isAccessible = true }
            .get(profiles) as MutableMap<MappingKey, ProfileSource>
    }

    @Test
    fun theDiagnosticsReportLeavesOutTheUsersNames() {
        graph.settingsRepository.setControllerSlotIds(listOf("uniq/aa", "", "", ""), listOf("Xbox", "", "", ""))
        graph.padNames.set("uniq/aa", "Grandma's Pad")

        val report = graph.buildDiagnosticsReport("summary")

        assertFalse(report, "Grandma" in report)
    }

    @Test
    fun theDiagnosticsReportCarriesTheAppSummary() {
        val report = graph.buildDiagnosticsReport("summary from the screen")

        assertTrue(report, report.contains("summary from the screen"))
    }

    @Test
    fun clearingTheLogsEmptiesTheDaemonLogAndDropsThePreviousOne() {
        val files = InputMirrorFiles(context)
        files.daemonLogFile.writeText("old output")
        files.previousDaemonLogFile.writeText("older output")

        graph.clearLogs()

        assertEquals("", files.daemonLogFile.readText())
        assertFalse(files.previousDaemonLogFile.exists())
    }

    @Test
    fun hooksBuiltByTheGraphStartWithNothingToRestore() {
        val hooks =
            graph.dockPadHookOrchestrator(
                object : DockPadHookOrchestrator.Callbacks {
                    override fun postNotification(notice: HookAction) = Unit

                    override fun postProblem(problem: DockPadHookOrchestrator.PackProblem) = Unit

                    override fun requestMirrorStop() = Unit
                },
            )

        assertFalse(hooks.hasPendingRestores())
        assertFalse(hooks.hasAppToReopen())
        assertTrue(File(context.filesDir, "system_extras_baselines.json").length() == 0L)
    }

    private companion object {
        const val NO_NODE = "/dev/input/event999"
    }
}
