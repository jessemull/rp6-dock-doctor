package com.odininputmirror.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.odininputmirror.MainActivity
import com.odininputmirror.domain.profile.describeProfileSource
import com.odininputmirror.ui.profile.ControllerSetupActions
import com.odininputmirror.ui.profile.ControllerSetupScreen
import com.odininputmirror.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Context.findMainActivity(): MainActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is MainActivity) return current
        current = current.baseContext
    }
    return null
}

/** RP6 Dock Doctor shell: left rail + right pane. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MirrorScreen(viewModel: MirrorViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wizardState by viewModel.mappingWizard.state.collectAsStateWithLifecycle()
    val testState by viewModel.controllerTest.state.collectAsStateWithLifecycle()
    val remapState by viewModel.remapEditor.state.collectAsStateWithLifecycle()

    var railTab by rememberSaveable { mutableStateOf(RailTab.Dock.name) }
    val selectedTab =
        when (railTab) {
            "Players" -> RailTab.Controllers
            else -> RailTab.entries.find { it.name == railTab } ?: RailTab.Dock
        }

    var wizardOpen by rememberSaveable { mutableStateOf(false) }
    var wizardPromptChecked by rememberSaveable { mutableStateOf(false) }
    var setupCompleted by remember { mutableStateOf<Boolean?>(null) }
    var setupSaveError by remember { mutableStateOf<String?>(null) }
    var builtInPickerOpen by remember { mutableStateOf(false) }
    var screenHasFocus by remember { mutableStateOf(false) }
    val tabFocus =
        remember {
            RailTab.entries.associateWith { FocusRequester() }
        }
    val appContext = LocalContext.current.applicationContext
    val context = LocalContext.current

    val settingsViewModel: SettingsViewModel =
        viewModel(factory = SettingsViewModel.factory(LocalContext.current))
    val settingsState by settingsViewModel.state.collectAsStateWithLifecycle()

    val controllersViewModel: ControllersViewModel =
        viewModel(factory = ControllersViewModel.factory(LocalContext.current))
    val setupScope = rememberCoroutineScope()

    fun markSetupDone() {
        setupScope.launch(Dispatchers.IO) {
            val graph =
                com.odininputmirror.data.InputMirrorGraph.of(
                    appContext,
                    forceDockMode = com.odininputmirror.BuildConfig.FORCE_DOCK_MODE_FOR_DEV,
                )
            val saved = runCatching { graph.settingsRepository.setSetupCompleted(true) }
            withContext(Dispatchers.Main) {
                saved
                    .onSuccess {
                        setupSaveError = null
                        setupCompleted = true
                        wizardOpen = false
                    }.onFailure { error ->
                        com.odininputmirror.data.AppLog
                            .w("MirrorScreen", "Could not save setup completion", error)
                        setupSaveError = "Could not save setup. Try Done again."
                    }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (setupCompleted != null) return@LaunchedEffect
        val graph =
            com.odininputmirror.data.InputMirrorGraph.of(
                appContext,
                forceDockMode = com.odininputmirror.BuildConfig.FORCE_DOCK_MODE_FOR_DEV,
            )
        val completed =
            withContext(Dispatchers.IO) {
                graph.settingsRepository.getSettings().setupCompleted
            }
        setupCompleted = completed
        if (!wizardPromptChecked) {
            wizardPromptChecked = true
            if (!completed) wizardOpen = true
        }
    }

    if (setupCompleted == null) {
        if (state.unsupported) {
            UnsupportedDeviceDialog(serviceUnresponsive = state.serviceUnresponsive)
        }
        if (state.settingsTooNew) {
            SettingsTooNewDialog(busy = state.busy, onReset = viewModel::resetTooNewSettings)
        }
        return
    }

    if (wizardOpen) {
        SetupWizardScreen(
            returningUser = setupCompleted == true,
            autoMirrorEnabled = state.autoMirrorEnabled,
            busy = state.busy,
            onAutoMirrorChange = viewModel::toggleAutoMirrorEnabled,
            controllersViewModel = controllersViewModel,
            onFinished = { markSetupDone() },
            onSkip = { markSetupDone() },
        )
        if (setupSaveError != null) {
            androidx.compose.material3.Text(setupSaveError!!)
        }
        if (state.unsupported) {
            UnsupportedDeviceDialog(serviceUnresponsive = state.serviceUnresponsive)
        }
        if (state.settingsTooNew) {
            SettingsTooNewDialog(busy = state.busy, onReset = viewModel::resetTooNewSettings)
        }
        return
    }

    if (testState.open) {
        LaunchedEffect(wizardState.saved) {
            if (wizardState.saved) viewModel.mappingSaved()
        }
        ControllerSetupScreen(
            test = testState,
            wizard = wizardState,
            remap = remapState,
            profileStatus =
                listOfNotNull(
                    state.profileSource?.let(::describeProfileSource),
                    if (state.migrationLost > 0) MIGRATION_LOST_NOTE else null,
                ).joinToString("\n").ifEmpty { null },
            actions =
                remember(viewModel) {
                    ControllerSetupActions(
                        onMapAll = { viewModel.mapControls() },
                        onSkip = { viewModel.mappingWizard.skip() },
                        onBack = { viewModel.mappingWizard.back() },
                        onFinishMapping = { viewModel.mappingWizard.finishLeavingRest() },
                        onCancelMapping = { viewModel.cancelMapping() },
                        onPickRow = { viewModel.remapEditor.startPicking(it) },
                        onPick = { viewModel.remapEditor.pick(it) },
                        onCancelPick = { viewModel.remapEditor.cancelPicking() },
                        onClearRemap = { viewModel.remapEditor.clear(it) },
                        onPreset = { viewModel.remapEditor.applyPreset(it) },
                        onResetToDefault = { viewModel.resetToDefault() },
                        onClose = { viewModel.closeControllerSetup() },
                    )
                },
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.onResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val inputModeManager = LocalInputModeManager.current
    val anchorFocus: () -> Boolean =
        remember(inputModeManager, selectedTab, tabFocus) {
            {
                inputModeManager.requestInputMode(InputMode.Keyboard)
                tabFocus[selectedTab]?.let { runCatching { it.requestFocus() }.isSuccess } == true
            }
        }
    // Restore gamepad focus seeding on window focus, but MainActivity skips while a text field edits
    // (suppressFocusAnchor) so IME open/close does not yank focus back to the rail.
    DisposableEffect(context, anchorFocus) {
        val activity = context.findMainActivity()
        // Only seed the rail when the pane has no focus. Re-anchoring on every window-focus flicker
        // (common when a Bluetooth pad disconnects) yanks focus out of Controllers onto the rail,
        // where a stale button KeyUp can activate Dock.
        activity?.onWindowFocused = {
            if (!screenHasFocus) {
                anchorFocus()
            }
        }
        onDispose { activity?.onWindowFocused = null }
    }
    val editorOpen = wizardState.open || remapState.open || testState.open
    LaunchedEffect(editorOpen) {
        if (editorOpen) return@LaunchedEffect
        inputModeManager.requestInputMode(InputMode.Keyboard)
        repeat(8) {
            if (screenHasFocus) return@LaunchedEffect
            anchorFocus()
            delay(40)
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Palette.screen)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            LeftRail(
                selected = selectedTab,
                onSelect = { railTab = it.name },
                tabFocus = tabFocus,
            )
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Palette.screen),
            ) {
                when (selectedTab) {
                    RailTab.Dock ->
                        DockPane(
                            mirror = state,
                            dockPad = settingsState.dockPad,
                            onMaster = settingsViewModel::setMasterEnabled,
                            onAutoMirror = viewModel::toggleAutoMirrorEnabled,
                            onTvPadMode = viewModel::setTvPadMode,
                            onOpenSetup = { wizardOpen = true },
                        )
                    RailTab.Gestures ->
                        GesturesPane(
                            mirror = state,
                            onHomeAsBack = viewModel::toggleHomeAsBack,
                            onComboKill = viewModel::toggleComboHoldKillApp,
                            onVirtualMouse = viewModel::toggleVirtualMouse,
                        )
                    RailTab.Controllers ->
                        ControllersScreen(
                            viewModel = controllersViewModel,
                            embedded = true,
                        )
                    RailTab.Extras ->
                        ExtrasPane(
                            dockPad = settingsState.dockPad,
                            busy = state.busy,
                            onSystemExtrasMaster = settingsViewModel::setSystemExtrasEnabled,
                            onToggleSystemExtra = settingsViewModel::toggleSystemExtra,
                        )
                    RailTab.Emulators ->
                        EmulatorsPane(
                            dockPad = settingsState.dockPad,
                            busy = state.busy,
                            onToggleEmulatorHook = settingsViewModel::toggleEmulatorHook,
                            onConnectDebounce = settingsViewModel::setConnectDebounceMs,
                            onDisconnectDebounce = settingsViewModel::setDisconnectDebounceMs,
                        )
                    RailTab.Settings ->
                        SettingsPane(
                            mirror = state,
                            settingsViewModel = settingsViewModel,
                            onOpenMapping = { viewModel.openControllerSetup() },
                            onOpenBuiltInPicker = { builtInPickerOpen = true },
                        )
                    RailTab.Help -> HelpPane()
                }
            }
        }
    }

    if (builtInPickerOpen) {
        ControllerPicker(
            title = "Select Internal Controller",
            emptyMessage = "No controllers detected. Connect the built-in controller and try again.",
            devices =
                state.devices.filter { device ->
                    val externalPath = state.externalDevice?.path
                    externalPath.isNullOrEmpty() || device.path != externalPath
                },
            selectedGuid = state.manualInternalGuid,
            selectInternal = true,
            onSelect = { device ->
                builtInPickerOpen = false
                viewModel.selectInternalController(device?.guid)
            },
            onClose = { builtInPickerOpen = false },
        )
    }

    if (state.unsupported) {
        UnsupportedDeviceDialog(serviceUnresponsive = state.serviceUnresponsive)
    }

    if (state.settingsTooNew) {
        SettingsTooNewDialog(busy = state.busy, onReset = viewModel::resetTooNewSettings)
    }
}

private const val MIGRATION_LOST_NOTE = "Part of your old mapping couldn't be carried over. Map again to fix it."
