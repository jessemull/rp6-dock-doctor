package com.odininputmirror.ui

import android.content.Context
import com.odininputmirror.data.pack.RumbleBridge
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.usecase.RestoreStock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private lateinit var context: Context
    private lateinit var cacheDir: File
    private lateinit var settings: FakeSettingsRepository

    @Before
    fun installMainDispatcher() {
        Dispatchers.setMain(dispatcher)
        context = RuntimeEnvironment.getApplication()
        cacheDir = File(context.cacheDir, "settings-vm-test").apply { mkdirs() }
        settings = FakeSettingsRepository()
    }

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun viewModel(
        report: String = "diag",
        onClear: () -> Unit = {},
        onReset: () -> PrivilegedResult<Unit> = {
            settings.resetToDefaults()
            PrivilegedResult.Ok(Unit)
        },
        onRestore: () -> RestoreStock.Report = { RestoreStock.Report(emptyList()) },
    ): Pair<SettingsViewModel, AtomicInteger> {
        val wakeCount = AtomicInteger(0)
        val vm =
            SettingsViewModel(
                appContext = context,
                deps =
                    SettingsDependencies(
                        settingsRepository = settings,
                        buildReport = { report },
                        clearLogs = onClear,
                        wakeSupervisor = { wakeCount.incrementAndGet() },
                        resetProduct = onReset,
                        restoreStock = onRestore,
                        loadDockPad = { DockPadSettingsUiState(masterEnabled = settings.state.masterEnabled) },
                        diagnosticsCacheDir = cacheDir,
                        testRumble = { RumbleBridge.Result.NotRunning },
                        ioDispatcher = dispatcher,
                    ),
            )
        return vm to wakeCount
    }

    @Test
    fun persistWritesSettingsAndWakesSupervisor() =
        runTest(dispatcher) {
            val (vm, wakes) = viewModel()
            advanceUntilIdle()

            vm.setMasterEnabled(false)
            advanceUntilIdle()

            assertFalse(settings.state.masterEnabled)
            assertEquals(1, wakes.get())
            assertFalse(vm.state.value.dockPad.masterEnabled)
        }

    @Test
    fun clearLogsRunsHookAndPublishesSuccess() =
        runTest(dispatcher) {
            var cleared = false
            val (vm, _) = viewModel(onClear = { cleared = true })
            advanceUntilIdle()

            vm.clearLogs()
            advanceUntilIdle()

            assertTrue(cleared)
            assertEquals("Logs cleared. Reproduce the problem, then export again.", vm.state.value.result)
            assertFalse(vm.state.value.resultIsError)
        }

    @Test
    fun resetProductRestoresDefaultsAndReportsSuccess() =
        runTest(dispatcher) {
            settings.state = settings.state.copy(setupCompleted = true, rumbleEnabled = false)
            val (vm, wakes) = viewModel()
            advanceUntilIdle()

            var dialogClosed = false
            vm.resetProduct { dialogClosed = true }
            advanceUntilIdle()

            assertTrue(dialogClosed)
            assertTrue(settings.state.rumbleEnabled)
            assertEquals(1, wakes.get())
            assertEquals("RP6 Dock Doctor was reset. Forwarding is off until you turn it on.", vm.state.value.result)
            assertFalse(vm.state.value.resultIsError)
        }

    @Test
    fun resetProductFailureReportsTheErrorAndLeavesTheDialogOpen() =
        runTest(dispatcher) {
            val (vm, wakes) =
                viewModel(
                    onReset = { PrivilegedResult.Failed(PrivilegedError.ResetBlocked("Dock extras")) },
                )
            advanceUntilIdle()

            var dialogClosed = false
            vm.resetProduct { dialogClosed = true }
            advanceUntilIdle()

            assertFalse(dialogClosed)
            assertEquals(0, wakes.get())
            assertTrue(vm.state.value.resultIsError)
            assertEquals(
                "Could not reset RP6 Dock Doctor: Dock extras could not be undone, so settings were not reset. " +
                    "Forwarding is off. Try again.",
                vm.state.value.result,
            )
        }

    @Test
    fun restoreStockPublishesTheStepReportUntilDismissed() =
        runTest(dispatcher) {
            val failed =
                RestoreStock.Report(
                    listOf(
                        RestoreStock.Step("Stop forwarding", ok = true, detail = "No forwarding process is running."),
                        RestoreStock.Step(
                            "Hidden controllers",
                            ok = false,
                            detail = "Some controller nodes are still hidden.",
                        ),
                    ),
                )
            val (vm, wakes) = viewModel(onRestore = { failed })
            advanceUntilIdle()

            vm.restoreStock()
            advanceUntilIdle()

            assertEquals(failed, vm.state.value.restoreReport)
            assertEquals(1, wakes.get())
            assertEquals("Restore stock did not finish. See the steps.", vm.state.value.result)

            vm.dismissRestoreReport()
            assertNull(vm.state.value.restoreReport)
        }

    @Test
    fun connectDebouncePersistUpdatesRepository() =
        runTest(dispatcher) {
            val (vm, wakes) = viewModel()
            advanceUntilIdle()

            vm.setConnectDebounceMs(450L)
            advanceUntilIdle()

            assertEquals(450L, settings.state.connectDebounceMs)
            assertEquals(1, wakes.get())
        }

    @Test
    fun anUnexpectedFailureShowsFixedWordsNotTheExceptionText() =
        runTest(dispatcher) {
            val (vm, _) = viewModel(onClear = { error("rm: /data/local/tmp/x: Permission denied") })
            advanceUntilIdle()

            vm.clearLogs()
            advanceUntilIdle()

            assertTrue(vm.state.value.resultIsError)
            assertEquals("Could not clear the logs. Try again; the app log has the details.", vm.state.value.result)
        }

    private class FakeSettingsRepository(
        var state: MirrorSettings = MirrorSettings(),
    ) : MirrorSettingsRepository {
        override fun getSettings(): MirrorSettings = state

        override fun setMasterEnabled(enabled: Boolean) {
            state = state.copy(masterEnabled = enabled)
        }

        override fun setConnectDebounceMs(ms: Long) {
            state = state.copy(connectDebounceMs = ms)
        }

        override fun bumpConfigGeneration() {
            state = state.copy(configGeneration = state.configGeneration + 1)
        }

        override fun setHomeAsBackEnabled(enabled: Boolean) = Unit

        override fun setComboHoldKillAppEnabled(enabled: Boolean) = Unit

        override fun setVirtualMouseEnabled(enabled: Boolean) = Unit

        override fun setAutoMirrorEnabled(enabled: Boolean) = Unit

        override fun setManualInternalController(guid: String?) = Unit

        override fun setManualExternalController(
            guid: String?,
            name: String?,
            id: String?,
        ) = Unit

        override fun setControllerSlotIds(
            ids: List<String>,
            names: List<String>?,
        ) = Unit

        override fun setDisconnectDebounceMs(ms: Long) = Unit

        override fun setRumbleEnabled(enabled: Boolean) = Unit

        override fun setRumbleStrength(strength: Int) = Unit

        override fun setHookPackageNames(packages: List<String>) = Unit

        override fun setSystemExtrasEnabled(enabled: Boolean) = Unit

        override fun setEnabledSystemExtraIds(ids: List<String>) = Unit

        override fun setSetupCompleted(completed: Boolean) = Unit

        override fun setManualModeOverride(mode: PadMode?) = Unit

        override fun resetToDefaults() {
            state = MirrorSettings()
        }
    }
}
