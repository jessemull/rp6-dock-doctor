package com.odininputmirror.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.odininputmirror.BuildConfig
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.pack.AutoCloseApp
import com.odininputmirror.data.pack.autoCloseApps
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.usecase.UndoSystemChanges
import com.odininputmirror.wakeSupervisor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "Settings"

data class DockPadSettingsUiState(
    val masterEnabled: Boolean = true,
    val systemExtrasEnabled: Boolean = false,
    val enabledSystemExtraIds: Set<String> = emptySet(),
    val systemExtras: List<SystemExtraPack> = emptyList(),
    val systemExtraChoices: Map<String, String> = emptyMap(),
    val systemExtraNumbers: Map<String, Int> = emptyMap(),
    val connectDebounceMs: Long = 300L,
    val disconnectDebounceMs: Long = 750L,
    val bluetoothReconnect: Boolean = true,
    val hookPackageNames: Set<String> = emptySet(),
    val autoCloseAppNames: List<String> = emptyList(),
    val installedApps: List<AutoCloseApp> = emptyList(),
)

data class SettingsUiState(
    // A report is being gathered. It takes a few privileged reads, so a second press waits.
    val working: Boolean = false,
    // What the last action did, in words, or null before the first one.
    val result: String? = null,
    val resultIsError: Boolean = false,
    // How many setting writes failed; a field showing an unstored value watches it.
    val saveFailures: Int = 0,
    val dockPad: DockPadSettingsUiState = DockPadSettingsUiState(),
    // The steps of a Turn Off that did not finish, shown until dismissed.
    val undoReport: UndoSystemChanges.Report? = null,
    // Why the last Reset failed, shown in its dialog.
    val resetError: String? = null,
)

/** What [SettingsViewModel] needs from the graph, as plain functions so a test can supply each one. */
class SettingsDependencies(
    val settingsRepository: MirrorSettingsRepository,
    val buildReport: () -> String,
    val clearLogs: () -> Unit,
    val wakeSupervisor: () -> Unit,
    val loadDockPad: suspend () -> DockPadSettingsUiState,
    // Asks Android about every launcher app, so it is read on opening and on return only.
    val loadInstalledApps: () -> List<AutoCloseApp>,
    val diagnosticsCacheDir: File,
    val resetProduct: () -> PrivilegedResult<Unit>,
    val turnOff: () -> UndoSystemChanges.Report,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    companion object {
        fun from(
            appContext: Context,
            graph: InputMirrorGraph,
        ) = SettingsDependencies(
            settingsRepository = graph.settingsRepository,
            buildReport = {
                graph.buildDiagnosticsReport(
                    "App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}, ${appContext.packageName}",
                )
            },
            clearLogs = graph::clearLogs,
            wakeSupervisor = { appContext.wakeSupervisor(TAG) },
            loadDockPad = { loadDockPad(graph) },
            loadInstalledApps = { autoCloseApps(appContext.packageManager, appContext.packageName) },
            diagnosticsCacheDir = File(appContext.cacheDir, CACHE_FOLDER),
            resetProduct = { graph.resetProduct() },
            turnOff = { graph.turnOff() },
        )

        // Must match res/xml/diagnostics_paths.xml.
        private const val CACHE_FOLDER = "diagnostics"

        private fun loadDockPad(graph: InputMirrorGraph): DockPadSettingsUiState {
            val settings = graph.settingsRepository.getSettings()
            val devicePack = graph.packLoader.loadDevicePack()
            return DockPadSettingsUiState(
                masterEnabled = settings.masterEnabled,
                systemExtrasEnabled = settings.systemExtrasEnabled,
                enabledSystemExtraIds = settings.enabledSystemExtraIds.toSet(),
                systemExtras = graph.systemExtraSupport.supported(devicePack?.systemExtras.orEmpty()),
                systemExtraChoices = settings.systemExtraChoices,
                systemExtraNumbers = settings.systemExtraNumbers,
                connectDebounceMs = settings.connectDebounceMs,
                disconnectDebounceMs = settings.disconnectDebounceMs,
                bluetoothReconnect = settings.bluetoothReconnect,
                hookPackageNames = settings.hookPackageNames.toSet(),
                autoCloseAppNames = settings.autoCloseAppNames,
            )
        }
    }
}

/**
 * Settings and diagnostics actions for the rail panes.
 *
 * Gathering blocks on privileged reads, so it runs on the IO dispatcher and the screen only ever sees
 * "working" and then a result.
 */
class SettingsViewModel(
    private val appContext: Context,
    private val deps: SettingsDependencies,
) : ViewModel() {
    private val settingsRepo get() = deps.settingsRepository

    private val ioDispatcher get() = deps.ioDispatcher

    // Dock-pad toggles read a list, change one entry, and write it back. Two of those at once both
    // read the same list and the slower write drops the other change.
    private val settingsWrite = Mutex()

    // The snapshot collector and a save both re-read; one at a time, so an older read cannot land last.
    private val dockPadRead = Mutex()

    // Guarded by dockPadRead.
    private var appsRead = false

    // The screen calls onResume as it opens, when the apps are being read already.
    private var opened = false

    // Turn Off was asked for while another action was running; it runs when that one ends.
    private var turnOffQueued = false

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            MirrorStateStore.undoReport.collect { report -> _state.update { it.copy(undoReport = report) } }
        }
        viewModelScope.launch {
            refreshDockPad()
            MirrorStateStore.snapshot.whileShown(_state).collect { refreshDockPad() }
        }
    }

    /** Read again on return: apps may have been installed or removed while the screen was away. */
    fun onResume() {
        val returning = opened
        opened = true
        if (returning) AppIcons.forget()
        viewModelScope.launch { refreshDockPad(rereadApps = returning) }
    }

    /**
     * Off is the one way to stop: it stops forwarding, brings hidden controllers back, writes back
     * dock extras and finishes a Bluetooth bounce, without closing any app. Settings stay.
     */
    fun setMasterEnabled(enabled: Boolean) {
        AppLog.i(TAG, "Dock switch pressed: ${if (enabled) "on" else "off"}")
        if (enabled) {
            turnOffQueued = false
            MirrorStateStore.publishUndoReport(null)
            persist { settingsRepo.setMasterEnabled(true) }
        } else {
            turnOff()
        }
    }

    /**
     * Setup's finish step: store that setup is done and turn RP6 Dock Doctor on. Setup
     * is how a user comes back from Reset (which leaves it off), so finishing it must leave it on.
     */
    fun finishSetup(onSaved: () -> Unit) {
        AppLog.i(TAG, "Setup finished: turning on")
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    settingsWrite.withLock {
                        settingsRepo.setSetupCompleted(true)
                        settingsRepo.setMasterEnabled(true)
                    }
                    deps.wakeSupervisor()
                }
                refreshDockPad()
                onSaved()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w(TAG, "Could not finish setup", error)
                _state.update {
                    it.copy(
                        result = appContext.getString(R.string.mirror_could_not_save_setup_try),
                        resultIsError = true,
                    )
                }
            }
        }
    }

    fun setSystemExtrasEnabled(enabled: Boolean) = persist { settingsRepo.setSystemExtrasEnabled(enabled) }

    fun toggleSystemExtra(
        id: String,
        enabled: Boolean,
    ) = persist {
        val settings = settingsRepo.getSettings()
        val next =
            if (enabled) {
                (settings.enabledSystemExtraIds + id).distinct()
            } else {
                settings.enabledSystemExtraIds.filter { it != id }
            }
        settingsRepo.setEnabledSystemExtraIds(next)
    }

    /**
     * Set extra [id] to [optionId], or to match the handheld when null. An option of another extra that
     * needed the old choice goes back to matching the handheld too.
     */
    fun setSystemExtraChoice(
        id: String,
        optionId: String?,
    ) {
        val extras = _state.value.dockPad.systemExtras
        persist {
            val saved = settingsRepo.getSettings().systemExtraChoices
            val next = if (optionId == null) saved - id else saved + (id to optionId)
            settingsRepo.setSystemExtraChoices(
                next.filter { (extraId, chosen) ->
                    val option = extras.firstOrNull { it.id == extraId }?.options?.firstOrNull { it.id == chosen }
                    option == null || option.isOffered(next)
                },
            )
        }
    }

    fun setSystemExtraNumber(
        id: String,
        number: Int,
    ) = persist {
        settingsRepo.setSystemExtraNumbers(settingsRepo.getSettings().systemExtraNumbers + (id to number))
    }

    fun setConnectDebounceMs(ms: Long) {
        persist { settingsRepo.setConnectDebounceMs(ms) }
    }

    fun setBluetoothReconnectEnabled(enabled: Boolean) {
        persist { settingsRepo.setBluetoothReconnectEnabled(enabled) }
    }

    fun setDisconnectDebounceMs(ms: Long) {
        persist { settingsRepo.setDisconnectDebounceMs(ms) }
    }

    /** Only apps [autoCloseApps] offers can be added: never a system app, the home screen or this app. */
    fun addAutoCloseApp(packageName: String) {
        if (_state.value.dockPad.installedApps
                .none { it.packageName == packageName }
        ) {
            _state.update {
                it.copy(
                    result = appContext.getString(R.string.emulators_cannot_add_that_app),
                    resultIsError = true,
                )
            }
            return
        }
        persist {
            val settings = settingsRepo.getSettings()
            settingsRepo.setAutoCloseAppNames((settings.autoCloseAppNames + packageName).distinct())
            settingsRepo.setHookPackageNames((settings.hookPackageNames + packageName).distinct())
        }
    }

    fun toggleAutoCloseApp(
        packageName: String,
        enabled: Boolean,
    ) = persist {
        val settings = settingsRepo.getSettings()
        val next =
            if (enabled) {
                (settings.hookPackageNames + packageName).distinct()
            } else {
                settings.hookPackageNames.filter { it != packageName }
            }
        // Written too: a list never saved is read from the apps switched on, and would lose this one.
        settingsRepo.setAutoCloseAppNames(settings.autoCloseAppNames)
        settingsRepo.setHookPackageNames(next)
    }

    fun removeAutoCloseApp(packageName: String) =
        persist {
            val settings = settingsRepo.getSettings()
            settingsRepo.setAutoCloseAppNames(settings.autoCloseAppNames.filter { it != packageName })
            settingsRepo.setHookPackageNames(settings.hookPackageNames.filter { it != packageName })
        }

    private fun persist(action: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    settingsWrite.withLock { action() }
                    deps.wakeSupervisor()
                }
                refreshDockPad()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w(TAG, "Could not save dock-pad setting", error)
                _state.update {
                    it.copy(
                        result = appContext.getString(R.string.settings_result_could_not_save_that_setting),
                        resultIsError = true,
                        saveFailures = it.saveFailures + 1,
                    )
                }
            }
        }
    }

    /** The snackbar showed [SettingsUiState.result]. */
    fun resultShown() {
        _state.update { it.copy(result = null, resultIsError = false) }
    }

    /** Surface the outcome of something the screen did itself, such as a page that would not open. */
    fun noteResult(
        message: String,
        isError: Boolean = false,
    ) {
        _state.update { it.copy(result = message, resultIsError = isError) }
    }

    private suspend fun refreshDockPad(rereadApps: Boolean = false) {
        dockPadRead.withLock {
            val dock =
                try {
                    withContext(ioDispatcher) {
                        val apps =
                            if (rereadApps ||
                                !appsRead
                            ) {
                                deps.loadInstalledApps()
                            } else {
                                _state.value.dockPad.installedApps
                            }
                        appsRead = true
                        deps.loadDockPad().copy(installedApps = apps)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    AppLog.w(TAG, "Could not read the settings", error)
                    return
                }
            // A queued Turn Off keeps the switch off although the stored value has not changed yet.
            _state.update { it.copy(dockPad = if (turnOffQueued) dock.copy(masterEnabled = false) else dock) }
        }
    }

    /**
     * Write a fresh report to the cache and hand back a shareable uri for it.
     *
     * [onReady] returns whether the share sheet actually opened. The success line is only published
     * when it did; a chooser failure is the result the screen shows instead.
     */
    fun prepareShare(onReady: (Uri) -> Boolean) =
        run(appContext.getString(R.string.settings_result_could_not_share_the_report)) {
            val file = writeReportToCache()
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.diagnostics", file)
            val opened = withContext(deps.mainDispatcher) { onReady(uri) }
            if (!opened) {
                throw UserFacingException(appContext.getString(R.string.settings_result_could_not_open_the_share))
            }
            appContext.getString(R.string.settings_result_report_ready_to_share, file.name)
        }

    /** Save a report in Downloads/Rp6DockDoctor, where a file manager or a PC over USB finds it. */
    fun saveToDownloads() =
        run(appContext.getString(R.string.settings_result_could_not_save_the_report)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw UserFacingException(
                    appContext.getString(R.string.settings_result_saving_to_downloads_needs_android),
                )
            }
            val name = reportFileName()
            val text = deps.buildReport()
            val resolver = appContext.contentResolver
            val values =
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_FOLDER")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            val uri =
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw UserFacingException(
                        appContext.getString(R.string.settings_result_android_refused_to_create_the),
                    )
            try {
                resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                    ?: throw UserFacingException(
                        appContext.getString(R.string.settings_result_android_refused_to_open_the),
                    )
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
            AppLog.i(TAG, "Diagnostics saved to Downloads/$DOWNLOAD_FOLDER/$name")
            appContext.getString(R.string.settings_result_saved_to_downloads, DOWNLOAD_FOLDER, name)
        }

    /** The step report lands in [SettingsUiState.undoReport] only when a step failed. */
    private fun turnOff() {
        _state.update { it.copy(dockPad = it.dockPad.copy(masterEnabled = false)) }
        turnOffQueued = _state.value.working
        if (turnOffQueued) {
            // The queued run dies with the screen, so the switch is stored off now and the supervisor
            // stands down. Not cancellable, so closing the app cannot drop the write.
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                withContext(NonCancellable) {
                    settingsWrite.withLock {
                        withContext(ioDispatcher) {
                            runCatching { settingsRepo.setMasterEnabled(false) }
                                .onSuccess { deps.wakeSupervisor() }
                                .onFailure { AppLog.w(TAG, "Could not save the switch", it) }
                        }
                    }
                }
            }
            return
        }
        run(appContext.getString(R.string.settings_result_could_not_turn_off)) {
            val report = settingsWrite.withLock { deps.turnOff() }
            // Held by the process, and before anything that suspends: the screen may be closing.
            if (!report.ok) MirrorStateStore.publishUndoReport(report)
            deps.wakeSupervisor()
            refreshDockPad()
            val unavailable = report.unavailable
            when {
                report.ok -> null
                unavailable != null -> unavailable.userMessage(appContext)
                else -> appContext.getString(R.string.settings_result_turn_off_did_not_finish)
            }
        }
    }

    fun dismissUndoReport() {
        MirrorStateStore.publishUndoReport(null)
        _state.update { it.copy(undoReport = null) }
    }

    /**
     * Turn off, then restore defaults and forget the Bluetooth allowlist. Setup stays done.
     * Notification permission stays with Android.
     */
    fun resetProduct(onReset: () -> Unit) =
        run(appContext.getString(R.string.settings_result_could_not_reset_rp6_dock), isReset = true) {
            AppLog.i(TAG, "Reset asked")
            val result = settingsWrite.withLock { deps.resetProduct() }
            if (result is PrivilegedResult.Failed) throw UserFacingException(result.error.userMessage(appContext))
            deps.wakeSupervisor()
            // The supervisor's snapshot carries no debounce, extras or app lists to prompt a re-read.
            refreshDockPad()
            withContext(deps.mainDispatcher) { onReset() }
            appContext.getString(R.string.settings_result_rp6_dock_doctor_was_reset)
        }

    fun clearLogs() =
        run(appContext.getString(R.string.settings_result_could_not_clear_the_logs)) {
            deps.clearLogs()
            cacheDir().listFiles()?.forEach { it.delete() }
            AppLog.i(TAG, "Logs cleared by the user")
            appContext.getString(R.string.settings_result_logs_cleared_reproduce_the_problem)
        }

    private fun run(
        failure: String,
        isReset: Boolean = false,
        action: suspend () -> String?,
    ) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, resetError = null) }
        viewModelScope.launch {
            val outcome = withContext(ioDispatcher) { runCatching { action() } }
            val cancelled = outcome.exceptionOrNull()
            if (cancelled is CancellationException) throw cancelled
            _state.update {
                outcome.fold(
                    onSuccess = { text ->
                        it.copy(working = false, result = text, resultIsError = false)
                    },
                    onFailure = { error ->
                        AppLog.w(TAG, failure, error)
                        val message =
                            if (error is UserFacingException) {
                                "$failure: ${error.message}"
                            } else {
                                appContext.getString(R.string.settings_result_try_again_the_app_log, failure)
                            }
                        it.copy(
                            working = false,
                            result = message,
                            resultIsError = true,
                            resetError = message.takeIf { isReset },
                        )
                    },
                )
            }
            if (turnOffQueued) turnOff()
        }
    }

    private fun writeReportToCache(): File {
        val dir = cacheDir()
        // One report at a time: the previous ones were already shared or abandoned.
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, reportFileName())
        file.writeText(deps.buildReport())
        return file
    }

    private fun cacheDir(): File = deps.diagnosticsCacheDir.apply { mkdirs() }

    companion object {
        private const val DOWNLOAD_FOLDER = "Rp6DockDoctor"

        val factory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY])
                    SettingsViewModel(app, SettingsDependencies.from(app, app.appGraph))
                }
            }
    }
}

private fun reportFileName(): String =
    "rp6-dock-doctor-diagnostics-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
