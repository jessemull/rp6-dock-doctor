package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.domain.fixtures.FakeMirrorRuntimeRepository
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsReportBuildTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun whatTheReportCouldNotReadIsSaidRatherThanLeftLookingEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val files = InputMirrorFiles(temp.newFolder("broken")) { ByteArrayInputStream(byteArrayOf()) }
        // A directory where the heartbeat belongs exists and cannot be read.
        assertTrue(files.heartbeatFile.mkdirs())
        val shell = RecordingShell()
        val settings =
            object : MirrorSettingsRepository by AndroidMirrorSettingsRepository(context) {
                override fun getSettings(): MirrorSettings = error("unreadable settings")
            }

        val report =
            DiagnosticsReport(
                shell = shell,
                files = files,
                settings = settings,
                dock =
                    object : DockStateRepository {
                        override fun isDockActive() = false
                    },
                process =
                    RootMirrorProcessRepository(
                        FakeMirrorRuntimeRepository(),
                        files,
                        { emptyMap() },
                        shell,
                        monoNow = { 0L },
                    ),
                devices = AndroidInputDeviceRepository(shell = shell),
                extrasBaselines = { null },
                bounceCounters = { "none" },
            ).build("app")

        assertTrue(report, report.startsWith("WARNING: chosen app names could not be masked"))
        assertTrue(report, report.contains("Heartbeat: unreadable"))
    }

    @Test
    fun theKernelsListIsReadOnceForTheWholeReport() {
        val context = RuntimeEnvironment.getApplication()
        val files = InputMirrorFiles(temp.newFolder("once")) { ByteArrayInputStream(byteArrayOf()) }
        val kernel = "I: Bus=0005 Vendor=2dc8 Product=301b Version=0001\nN: Name=\"Spare Pad\"\nH: Handlers=event9"
        val shell = RecordingShell().apply { readResult = { if ("bus/input" in it) kernel else "" } }
        val devices = AndroidInputDeviceRepository(shell = shell)

        val report =
            DiagnosticsReport(
                shell = shell,
                files = files,
                settings = AndroidMirrorSettingsRepository(context),
                dock =
                    object : DockStateRepository {
                        override fun isDockActive() = false
                    },
                process =
                    RootMirrorProcessRepository(
                        FakeMirrorRuntimeRepository(),
                        files,
                        { emptyMap() },
                        shell,
                        monoNow = { 0L },
                    ),
                devices = devices,
                extrasBaselines = { null },
                bounceCounters = { "none" },
                kernelText = devices::kernelText,
            ).build("app")

        assertTrue(report, report.contains("N: Name=\"Spare Pad\""))
        assertEquals(1, shell.reads.count { "bus/input" in it })
    }

    @Test
    fun theHeartbeatAgeComesFromItsStampNotTheFilesTime() {
        val context = RuntimeEnvironment.getApplication()
        val files = InputMirrorFiles(temp.newFolder("beat")) { ByteArrayInputStream(byteArrayOf()) }
        files.heartbeatFile.writeText("1000\n")
        assertTrue(files.heartbeatFile.setLastModified(1L))
        val shell = RecordingShell()

        val report =
            DiagnosticsReport(
                shell = shell,
                files = files,
                settings = AndroidMirrorSettingsRepository(context),
                dock =
                    object : DockStateRepository {
                        override fun isDockActive() = false
                    },
                process =
                    RootMirrorProcessRepository(
                        FakeMirrorRuntimeRepository(),
                        files,
                        { emptyMap() },
                        shell,
                        monoNow = { 0L },
                    ),
                devices = AndroidInputDeviceRepository(shell = shell),
                extrasBaselines = { null },
                bounceCounters = { "none" },
                uptimeNow = { 13_000L },
            ).build("app")

        assertTrue(report, report.contains("Heartbeat: 12s old"))
        assertTrue(report, report.contains("Bluetooth Reconnect: on"))
    }

    @Test
    fun theBuiltReportCarriesNoAddressAndNoChosenApp() {
        val context = RuntimeEnvironment.getApplication()
        val files = InputMirrorFiles(temp.newFolder("files")) { ByteArrayInputStream(byteArrayOf()) }
        val shell = RecordingShell(readResult = { "U: Uniq=aa:bb:cc:12:34:56" })
        val settings = AndroidMirrorSettingsRepository(context)
        settings.setHookPackageNames(listOf("com.retroarch"))
        settings.setBluetoothReconnectEnabled(false)
        HookEventLog.clear()
        HookEventLog.record("forceStop com.retroarch")
        HookEventLog.record("launch org.removed.since")

        val report =
            DiagnosticsReport(
                shell = shell,
                files = files,
                settings = settings,
                dock =
                    object : DockStateRepository {
                        override fun isDockActive() = false
                    },
                process =
                    RootMirrorProcessRepository(
                        FakeMirrorRuntimeRepository(),
                        files,
                        { emptyMap() },
                        shell,
                        monoNow = { 0L },
                    ),
                devices = AndroidInputDeviceRepository(shell = shell),
                extrasBaselines = { null },
                bounceCounters = { "none" },
            ).build("app")

        assertTrue(report.contains("Bluetooth Reconnect: off"))
        assertTrue(report.contains("Uniq=#"))
        assertFalse(report.contains("12:34:56"))
        assertFalse(report.contains("com.retroarch"))
        assertFalse(report.contains("org.removed.since"))
    }
}
