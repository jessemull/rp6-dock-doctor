package com.odininputmirror.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.lifecycle.ViewModelStore
import com.odininputmirror.MainApplication
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.SettingsBackup
import com.odininputmirror.data.pack.AutoCloseApp
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.pack.ExtraOption
import com.odininputmirror.domain.pack.OptionRequirement
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.usecase.UndoSystemChanges
import com.odininputmirror.forgetPublishedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private lateinit var context: Context
    private lateinit var cacheDir: File
    private lateinit var settings: FakeSettingsRepository
    private val graph get() = context.appGraph
    private var appReads = 0
    private val installed = mutableListOf(AutoCloseApp("com.example.emu", "Emu"))

    @Before
    fun installMainDispatcher() {
        Dispatchers.setMain(dispatcher)
        context = RuntimeEnvironment.getApplication()
        forgetPublishedState()
        cacheDir = File(context.cacheDir, "settings-vm-test").apply { mkdirs() }
        settings = FakeSettingsRepository()
    }

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private val extras =
        listOf(
            extra("performance", ExtraOption("standard", "", emptyList()), ExtraOption("high", "", emptyList())),
            extra(
                "fan",
                ExtraOption(
                    "off",
                    "",
                    emptyList(),
                    requires = OptionRequirement("performance", setOf("standard")),
                ),
            ),
        )

    private fun extra(
        id: String,
        vararg options: ExtraOption,
    ) = SystemExtraPack(id, id, "", emptyList(), emptyList(), options = options.toList())

    private fun viewModel(
        report: String = "diag",
        repository: MirrorSettingsRepository? = null,
        onClear: () -> Unit = {},
        onReset: () -> PrivilegedResult<Unit> = {
            settings.resetToDefaults()
            PrivilegedResult.Ok(Unit)
        },
        onTurnOff: () -> UndoSystemChanges.Report = {
            settings.setMasterEnabled(false)
            UndoSystemChanges.Report(emptyList())
        },
        backup: BackupActions = NoBackup,
    ): Pair<SettingsViewModel, AtomicInteger> {
        val wakeCount = AtomicInteger(0)
        val vm =
            SettingsViewModel(
                appContext = context,
                deps =
                    SettingsDependencies(
                        settingsRepository = repository ?: settings,
                        buildReport = { report },
                        clearLogs = onClear,
                        wakeSupervisor = { wakeCount.incrementAndGet() },
                        resetProduct = onReset,
                        turnOff = onTurnOff,
                        backup = backup,
                        loadDockPad = {
                            DockPadSettingsUiState(
                                masterEnabled = settings.state.masterEnabled,
                                connectDebounceMs = settings.state.connectDebounceMs,
                                systemExtras = extras,
                            )
                        },
                        loadInstalledApps = {
                            appReads++
                            installed.toList()
                        },
                        diagnosticsCacheDir = cacheDir,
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
    fun choosingAnOptionKeepsTheOthersAndMatchHandheldForgetsIt() =
        runTest(dispatcher) {
            val (vm, wakes) = viewModel()
            advanceUntilIdle()

            vm.setSystemExtraChoice("performance", "standard")
            vm.setSystemExtraChoice("fan", "off")
            advanceUntilIdle()
            assertEquals(mapOf("performance" to "standard", "fan" to "off"), settings.state.systemExtraChoices)
            assertEquals(2, wakes.get())

            vm.setSystemExtraChoice("fan", null)
            advanceUntilIdle()
            assertEquals(mapOf("performance" to "standard"), settings.state.systemExtraChoices)
        }

    @Test
    fun fanOffGoesBackToMatchHandheldWhenPerformanceChanges() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()
            for (next in listOf("high", null)) {
                settings.state =
                    settings.state.copy(systemExtraChoices = mapOf("performance" to "standard", "fan" to "off"))

                vm.setSystemExtraChoice("performance", next)
                advanceUntilIdle()

                assertEquals(next, settings.state.systemExtraChoices["performance"])
                assertFalse("fan" in settings.state.systemExtraChoices)
            }
        }

    @Test
    fun anExtrasNumberIsSaved() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.setSystemExtraNumber("fan", 70)
            advanceUntilIdle()

            assertEquals(mapOf("fan" to 70), settings.state.systemExtraNumbers)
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
            assertEquals("Logs cleared. Make the problem happen again, then share the report.", vm.state.value.result)
            assertFalse(vm.state.value.resultIsError)
        }

    @Test
    fun resetProductRestoresDefaultsAndReportsSuccess() =
        runTest(dispatcher) {
            settings.state = settings.state.copy(setupCompleted = true, homeAsBack = true)
            val (vm, wakes) = viewModel()
            advanceUntilIdle()

            var dialogClosed = false
            vm.resetProduct { dialogClosed = true }
            advanceUntilIdle()

            assertTrue(dialogClosed)
            assertFalse(settings.state.homeAsBack)
            assertEquals(1, wakes.get())
            assertEquals("RP6 Dock Doctor was reset. Forwarding is off until you turn it on.", vm.state.value.result)
            assertFalse(vm.state.value.resultIsError)
        }

    @Test
    fun setupAfterAResetEndsWithRp6DockDoctorOn() =
        runTest(dispatcher) {
            settings.state = settings.state.copy(setupCompleted = true, masterEnabled = true)
            // As the real reset does: defaults, but off until the user turns it on.
            val (vm, wakes) =
                viewModel(onReset = {
                    settings.state = MirrorSettings(masterEnabled = false)
                    PrivilegedResult.Ok(Unit)
                })
            advanceUntilIdle()

            vm.resetProduct {}
            advanceUntilIdle()
            assertFalse(settings.state.masterEnabled)
            assertFalse(settings.state.setupCompleted)

            var saved = false
            vm.finishSetup { saved = true }
            advanceUntilIdle()

            assertTrue(saved)
            assertTrue(settings.state.setupCompleted)
            assertTrue(settings.state.masterEnabled)
            assertTrue(vm.state.value.dockPad.masterEnabled)
            assertEquals(2, wakes.get())
        }

    @Test
    fun resetProductFailureReportsTheErrorAndLeavesTheDialogOpen() =
        runTest(dispatcher) {
            val (vm, wakes) =
                viewModel(
                    onReset = { PrivilegedResult.Failed(PrivilegedError.ResetBlocked(RestoreStep.DockExtras)) },
                )
            advanceUntilIdle()

            var dialogClosed = false
            vm.resetProduct { dialogClosed = true }
            advanceUntilIdle()

            assertFalse(dialogClosed)
            assertEquals(0, wakes.get())
            assertTrue(vm.state.value.resultIsError)
            assertEquals(
                "Could not reset RP6 Dock Doctor: Dock Extras could not be undone, so settings were not reset. " +
                    "Forwarding is off. Try again.",
                vm.state.value.result,
            )
        }

    @Test
    fun turningOffRunsTheUndoAndReportsSuccessWithoutSteps() =
        runTest(dispatcher) {
            var undos = 0
            val (vm, wakes) =
                viewModel(onTurnOff = {
                    undos++
                    settings.setMasterEnabled(false)
                    UndoSystemChanges.Report(emptyList())
                })
            advanceUntilIdle()

            vm.setMasterEnabled(false)
            advanceUntilIdle()

            assertEquals(1, undos)
            assertFalse(vm.state.value.dockPad.masterEnabled)
            assertNull(vm.state.value.undoReport)
            assertEquals(1, wakes.get())
            assertNull(vm.state.value.result)
        }

    @Test
    fun turningOnOnlySavesTheSwitch() =
        runTest(dispatcher) {
            var undos = 0
            settings.setMasterEnabled(false)
            val (vm, _) =
                viewModel(onTurnOff = {
                    undos++
                    UndoSystemChanges.Report(emptyList())
                })
            advanceUntilIdle()

            vm.setMasterEnabled(true)
            advanceUntilIdle()

            assertEquals(0, undos)
            assertTrue(settings.state.masterEnabled)
        }

    @Test
    fun aTurnOffThatDidNotFinishPublishesTheStepReportUntilDismissed() =
        runTest(dispatcher) {
            val failed =
                UndoSystemChanges.Report(
                    listOf(
                        UndoSystemChanges.Step(
                            RestoreStep.StopForwarding,
                            ok = true,
                            detail = RestoreDetail.NoForwardingProcess,
                        ),
                        UndoSystemChanges.Step(
                            RestoreStep.HiddenControllers,
                            ok = false,
                            detail = RestoreDetail.ControllersStillHidden,
                        ),
                    ),
                )
            val (vm, wakes) = viewModel(onTurnOff = { failed })
            advanceUntilIdle()

            vm.setMasterEnabled(false)
            advanceUntilIdle()

            assertEquals(failed, vm.state.value.undoReport)
            assertEquals(1, wakes.get())
            assertEquals(
                "RP6 Dock Doctor is off, but something could not be undone. See the steps.",
                vm.state.value.result,
            )

            vm.dismissUndoReport()
            assertNull(vm.state.value.undoReport)
        }

    @Test
    fun turnOffDuringAnotherActionRunsWhenThatOneEnds() =
        runTest(dispatcher) {
            var turnedOff = 0
            val (vm, _) =
                viewModel(onTurnOff = {
                    turnedOff++
                    settings.setMasterEnabled(false)
                    UndoSystemChanges.Report(emptyList())
                })
            advanceUntilIdle()

            vm.clearLogs()
            vm.setMasterEnabled(false)
            assertFalse(vm.state.value.dockPad.masterEnabled)
            advanceUntilIdle()

            assertEquals(1, turnedOff)
            assertFalse(settings.state.masterEnabled)
        }

    @Test
    fun turningBackOnCancelsAQueuedTurnOff() =
        runTest(dispatcher) {
            var turnedOff = 0
            val (vm, _) =
                viewModel(onTurnOff = {
                    turnedOff++
                    UndoSystemChanges.Report(emptyList())
                })
            advanceUntilIdle()

            vm.clearLogs()
            vm.setMasterEnabled(false)
            vm.setMasterEnabled(true)
            advanceUntilIdle()

            assertEquals(0, turnedOff)
            assertTrue(settings.state.masterEnabled)
        }

    @Test
    fun aTurnOffStillWaitingWhenTheScreenClosesIsSaved() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            val store = ViewModelStore().apply { put("settings", vm) }
            advanceUntilIdle()

            vm.clearLogs()
            vm.setMasterEnabled(false)
            store.clear()
            advanceUntilIdle()

            assertFalse(settings.state.masterEnabled)
        }

    @Test
    fun aTurnOffThatFailsAfterTheScreenClosedIsReportedOnTheNextOne() =
        runTest(dispatcher) {
            val failed =
                UndoSystemChanges.Report(
                    listOf(
                        UndoSystemChanges.Step(
                            RestoreStep.HiddenControllers,
                            ok = false,
                            detail = RestoreDetail.ControllersStillHidden,
                        ),
                    ),
                )
            val store = ViewModelStore()
            val (vm, _) =
                viewModel(onTurnOff = {
                    store.clear()
                    failed
                })
            store.put("settings", vm)
            advanceUntilIdle()

            vm.setMasterEnabled(false)
            advanceUntilIdle()
            val (next, _) = viewModel()
            advanceUntilIdle()

            assertEquals(failed, next.state.value.undoReport)
            next.dismissUndoReport()
            val (third, _) = viewModel()
            advanceUntilIdle()
            assertNull(third.state.value.undoReport)
        }

    @Test
    fun theScreenShowsBluetoothReconnectAsSaved() =
        runTest(dispatcher) {
            val graph = (context.applicationContext as MainApplication).graph
            graph.settingsRepository.setBluetoothReconnectEnabled(false)

            val shown = SettingsDependencies.from(context, graph).loadDockPad()

            assertFalse(shown.bluetoothReconnect)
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
            assertEquals("Could not clear the logs. Try again. The app log has the details.", vm.state.value.result)
        }

    @Test
    fun resetReadsTheSettingsAgain() =
        runTest(dispatcher) {
            settings.state = settings.state.copy(connectDebounceMs = 900L)
            val (vm, _) = viewModel()
            advanceUntilIdle()
            assertEquals(900L, vm.state.value.dockPad.connectDebounceMs)

            vm.resetProduct {}
            advanceUntilIdle()

            assertEquals(300L, vm.state.value.dockPad.connectDebounceMs)
        }

    @Test
    fun aFailedResetKeepsItsReasonForTheDialogAfterTheSnackbar() =
        runTest(dispatcher) {
            val (vm, _) =
                viewModel(onReset = { PrivilegedResult.Failed(PrivilegedError.ResetBlocked(RestoreStep.DockExtras)) })
            advanceUntilIdle()

            vm.resetProduct {}
            advanceUntilIdle()
            vm.resultShown()

            assertTrue(
                vm.state.value.resetError
                    .orEmpty()
                    .startsWith("Could not reset"),
            )
            vm.clearLogs()
            advanceUntilIdle()
            assertNull(vm.state.value.resetError)
        }

    @Test
    fun autoCloseAppsAreAddedSwitchedAndRemoved() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.addAutoCloseApp("com.example.emu")
            advanceUntilIdle()
            assertEquals(listOf("com.example.emu"), settings.state.autoCloseAppNames)
            assertEquals(listOf("com.example.emu"), settings.state.hookPackageNames)

            vm.toggleAutoCloseApp("com.example.emu", false)
            advanceUntilIdle()
            assertEquals(listOf("com.example.emu"), settings.state.autoCloseAppNames)
            assertEquals(emptyList<String>(), settings.state.hookPackageNames)

            vm.toggleAutoCloseApp("com.example.emu", true)
            advanceUntilIdle()
            vm.removeAutoCloseApp("com.example.emu")
            advanceUntilIdle()
            assertEquals(emptyList<String>(), settings.state.autoCloseAppNames)
            assertEquals(emptyList<String>(), settings.state.hookPackageNames)
        }

    @Test
    fun switchingOffAnAppFromBeforeTheListWasSavedKeepsItsRow() =
        runTest(dispatcher) {
            val real =
                com.odininputmirror.data
                    .InputMirrorGraph(context, false)
                    .settingsRepository
            real.setHookPackageNames(listOf("com.example.emu"))
            val (vm, _) = viewModel(repository = real)
            advanceUntilIdle()

            vm.toggleAutoCloseApp("com.example.emu", false)
            advanceUntilIdle()

            assertEquals(listOf("com.example.emu"), real.getSettings().autoCloseAppNames)
            assertEquals(emptyList<String>(), real.getSettings().hookPackageNames)
        }

    @Test
    fun comingBackReadsTheInstalledAppsAgain() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()
            // The screen opening is not a return: the apps were read a moment ago.
            vm.onResume()
            advanceUntilIdle()
            assertEquals(1, appReads)
            installed += AutoCloseApp("com.example.new", "New")

            vm.onResume()
            advanceUntilIdle()

            assertEquals(installed, vm.state.value.dockPad.installedApps)
            assertEquals(2, appReads)
        }

    @Test
    fun savingASettingDoesNotListTheInstalledAppsAgain() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.setConnectDebounceMs(450L)
            advanceUntilIdle()

            assertEquals(450L, vm.state.value.dockPad.connectDebounceMs)
            assertEquals(installed, vm.state.value.dockPad.installedApps)
            assertEquals(1, appReads)
        }

    @Test
    fun aPublishedStatusIsReadForOnlyWhileTheScreenShows() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()
            settings.setConnectDebounceMs(450L)

            MirrorStateStore.publish(devices = emptyList(), status = graph.getMirrorStatus(running = false))
            advanceUntilIdle()
            assertEquals(300L, vm.state.value.dockPad.connectDebounceMs)

            val screen = launch { vm.state.collect {} }
            advanceUntilIdle()
            assertEquals(450L, vm.state.value.dockPad.connectDebounceMs)
            screen.cancel()
        }

    @Test
    fun anAppThatWasNotOfferedIsNotAdded() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.addAutoCloseApp("com.android.settings")
            advanceUntilIdle()

            assertEquals(emptyList<String>(), settings.state.autoCloseAppNames)
            assertTrue(vm.state.value.resultIsError)
        }

    @Test
    fun aShareSheetThatDoesNotOpenIsReportedAsAFailure() =
        runTest(dispatcher) {
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.prepareShare { false }
            advanceUntilIdle()

            assertTrue(vm.state.value.resultIsError)
            assertTrue(
                vm.state.value.result
                    .orEmpty()
                    .startsWith("Could not share the report"),
            )
        }

    @Test
    fun aReportThatCannotBeWrittenLeavesNoHalfMadeDownload() =
        runTest(dispatcher) {
            val media = Robolectric.buildContentProvider(RefusingMedia::class.java).create("media").get()
            val (vm, _) = viewModel()
            advanceUntilIdle()

            vm.saveToDownloads()
            advanceUntilIdle()

            assertTrue(vm.state.value.resultIsError)
            assertEquals(1, media.deleted)
        }

    @Test
    fun aBackupIsNotReadPastTheMostOneCanHold() =
        runTest(dispatcher) {
            var checked = 0
            val (vm, _) =
                viewModel(
                    backup =
                        BackupActions({ "" }, {
                            checked++
                            error("too much to read")
                        }, {}),
                )
            val file = Uri.parse("content://files/huge")
            val content = ByteArray(SettingsBackup.MAX_CHARS * 2).inputStream()
            shadowOf(context.contentResolver).registerInputStream(file, content)
            advanceUntilIdle()

            vm.backup.open(file)
            advanceUntilIdle()

            assertEquals(0, checked)
            // One chunk past the limit at most; the rest is never asked for.
            assertTrue("${content.available()} left", content.available() > SettingsBackup.MAX_CHARS * 9 / 10)
            assertTrue(vm.state.value.resultIsError)
            assertTrue(
                vm.state.value.result
                    .orEmpty()
                    .contains(context.getString(R.string.backup_too_large)),
            )
        }

    private fun restoring(extras: String) =
        runTest(dispatcher) {
            val graph = InputMirrorGraph(context, false)
            val file = JSONObject(graph.backup.export())
            file.getJSONObject("settings").put("enabled_system_extra_ids", extras)
            val (vm, wakes) =
                viewModel(
                    backup =
                        BackupActions(graph.backup::export, graph.backup::check) {
                            settings.setConnectDebounceMs(1_234)
                        },
                )
            var restores = 0
            val watching = launch { vm.backup.restored.collect { restores++ } }
            advanceUntilIdle()

            vm.backup.restore(graph.backup.check(file.toString()))
            advanceUntilIdle()
            watching.cancel()

            assertEquals(1, wakes.get())
            assertEquals(1, restores)
            assertEquals("read again", 1_234L, vm.state.value.dockPad.connectDebounceMs)
            assertFalse(vm.state.value.resultIsError)
            result = vm.state.value.result
        }

    private var result: String? = null

    @Test
    fun aRestoreWakesTheSupervisorAndReadsTheSettingsAgain() {
        restoring(extras = "")
        assertEquals(context.getString(R.string.settings_result_backup_restored), result)
    }

    @Test
    fun aRestoreSaysWhenSomethingWasLeftOut() {
        restoring(extras = "not_here")
        assertEquals(context.getString(R.string.settings_result_backup_restored_in_part), result)
    }

    @Test
    fun aSavedBackupIsAFinishedFileInTheDownloadsFolder() =
        runTest(dispatcher) {
            val media = Robolectric.buildContentProvider(KeepingMedia::class.java).create("media").get()
            val (vm, _) = viewModel(backup = BackupActions({ "the backup" }, { error("not read") }, {}))
            advanceUntilIdle()

            vm.backup.save()
            advanceUntilIdle()

            assertFalse(vm.state.value.result, vm.state.value.resultIsError)
            assertEquals("the backup", media.file.readText())
            assertEquals("Download/Rp6DockDoctor", media.values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
            val name = media.values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
            assertTrue(name, Regex("rp6-dock-doctor-backup-.*\\.json").matches(name))
            assertEquals(0, media.values.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
            assertEquals(0, media.deleted)
        }

    class KeepingMedia : RefusingMedia() {
        val values = ContentValues()
        val file: File = File.createTempFile("download", null)

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri = super.insert(uri, values).also { this.values.putAll(values) }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_WRITE_ONLY)

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            this.values.putAll(values)
            return 1
        }
    }

    open class RefusingMedia : ContentProvider() {
        var deleted = 0

        override fun onCreate() = true

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri = Uri.withAppendedPath(uri, "1")

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor = throw FileNotFoundException("refused")

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            deleted++
            return 1
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String? = null
    }

    private class FakeSettingsRepository(
        var state: MirrorSettings = MirrorSettings(),
    ) : MirrorSettingsRepository {
        override fun getSettings(): MirrorSettings = state

        override fun setMasterEnabled(enabled: Boolean) {
            state = state.copy(masterEnabled = enabled)
        }

        override fun setBluetoothReconnectEnabled(enabled: Boolean) {
            state = state.copy(bluetoothReconnect = enabled)
        }

        override fun setConnectDebounceMs(ms: Long) {
            state = state.copy(connectDebounceMs = ms)
        }

        override fun bumpConfigGeneration() {
            state = state.copy(configGeneration = state.configGeneration + 1)
        }

        override fun setHomeAsBackEnabled(enabled: Boolean) = Unit

        override fun setSelectR1HomeEnabled(enabled: Boolean) = Unit

        override fun setSelectL1BackEnabled(enabled: Boolean) = Unit

        override fun setVirtualMouseEnabled(enabled: Boolean) = Unit

        override fun setDockController(choice: com.odininputmirror.domain.model.DockController) = Unit

        override fun setManualInternalController(
            guid: String?,
            id: String?,
        ) = Unit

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

        override fun setHookPackageNames(packages: List<String>) {
            state = state.copy(hookPackageNames = packages)
        }

        override fun setAutoCloseAppNames(packages: List<String>) {
            state = state.copy(autoCloseAppNames = packages)
        }

        override fun setSystemExtrasEnabled(enabled: Boolean) = Unit

        override fun setEnabledSystemExtraIds(ids: List<String>) = Unit

        override fun setSystemExtraChoices(choices: Map<String, String>) {
            state = state.copy(systemExtraChoices = choices)
        }

        override fun setSystemExtraNumbers(numbers: Map<String, Int>) {
            state = state.copy(systemExtraNumbers = numbers)
        }

        override fun setSetupCompleted(completed: Boolean) {
            state = state.copy(setupCompleted = completed)
        }

        override fun resetToDefaults() {
            state = MirrorSettings(masterEnabled = false)
        }
    }
}
