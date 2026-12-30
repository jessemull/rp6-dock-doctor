package com.odininputmirror.data

import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.profile.FaceLink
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
        assertEquals(FaceLink.NONE, graph.faceLink(pad))
        graph.forgetResolvedProfiles()
        assertNull(graph.currentProfile(pad))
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
