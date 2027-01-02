package com.odininputmirror.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.odininputmirror.R
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.profile.ControllerSetupActions
import com.odininputmirror.ui.profile.ControllerSetupScreen
import com.odininputmirror.ui.profile.MappingActions
import com.odininputmirror.ui.profile.PadLayout
import com.odininputmirror.ui.profile.PreloadPadDrawings
import com.odininputmirror.ui.profile.RemapUiState
import com.odininputmirror.ui.profile.SessionActions
import com.odininputmirror.ui.profile.TestUiState
import com.odininputmirror.ui.profile.WizardUiState
import kotlinx.coroutines.delay

/** RP6 Dock Doctor shell: left rail + right pane. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MirrorScreen(viewModel: MirrorViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wizardState by viewModel.mappingWizard.state.collectAsStateWithLifecycle()
    val testState by viewModel.controllerTest.state.collectAsStateWithLifecycle()
    val remapState by viewModel.remapEditor.state.collectAsStateWithLifecycle()
    val padLayout by viewModel.padLayout.layout.collectAsStateWithLifecycle()

    var railTab by rememberSaveable { mutableStateOf(RailTab.Dock.name) }
    val selectedTab = RailTab.entries.find { it.name == railTab } ?: RailTab.Dock

    var wizardOpen by rememberSaveable { mutableStateOf(false) }
    var wizardPromptChecked by rememberSaveable { mutableStateOf(false) }
    var screenHasFocus by remember { mutableStateOf(false) }
    val tabFocus =
        remember {
            RailTab.entries.associateWith { FocusRequester() }
        }

    val settingsViewModel: SettingsViewModel =
        viewModel(factory = SettingsViewModel.factory)
    val settingsState by settingsViewModel.state.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val tileAdded = stringResource(R.string.dock_tile_added)
    val tileNotAdded = stringResource(R.string.dock_tile_not_added)
    val notificationSettingsFailed = stringResource(R.string.settings_could_not_open_notification_settings)
    val controllersViewModel: ControllersViewModel =
        viewModel(factory = ControllersViewModel.factory)
    FaceKeyReloads(viewModel, settingsViewModel)
    PreloadPadDrawings()
    val gestures =
        remember(viewModel) {
            GestureActions(
                onHomeAsBack = viewModel::toggleHomeAsBack,
                onSelectL1Back = viewModel::toggleSelectL1Back,
                onSelectR1Home = viewModel::toggleSelectR1Home,
                onVirtualMouse = viewModel::toggleVirtualMouse,
            )
        }

    val setupCompleted = state.setupCompleted
    LaunchedEffect(setupCompleted) {
        if (setupCompleted == null || wizardPromptChecked) return@LaunchedEffect
        wizardPromptChecked = true
        if (!setupCompleted) wizardOpen = true
    }
    if (setupCompleted == null) {
        if (state.unsupported) {
            UnsupportedNotice(state, settingsViewModel)
        }
        if (state.settingsTooNew) {
            SettingsTooNewDialog(
                busy = state.busy,
                onReset = viewModel::resetTooNewSettings,
                error = state.settingsResetError,
            )
        }
        return
    }

    // Above setup and Map, which return early: closing one of them is not a return to the app.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.onResume()
                    settingsViewModel.onResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (wizardOpen) {
        Box(Modifier.fillMaxSize()) {
            SetupWizardScreen(
                returningUser = setupCompleted == true,
                mirror = state,
                onDockController = viewModel::setDockController,
                gestures = gestures,
                controllersViewModel = controllersViewModel,
                onMapButtons = viewModel::openControllerSetup,
                covered = testState.open || state.setupShown,
                onFinished = {
                    settingsViewModel.finishSetup {
                        viewModel.setupFinished()
                        wizardOpen = false
                    }
                },
                onSkip = { viewModel.markSetupDone { wizardOpen = false } },
                onNotificationSettingsFailed = {
                    settingsViewModel.noteResult(
                        notificationSettingsFailed,
                        isError = true,
                    )
                },
            )
            if (testState.open || state.setupShown) {
                ControllerSetupOverlay(
                    viewModel = viewModel,
                    state = state,
                    wizardState = wizardState,
                    testState = testState,
                    remapState = remapState,
                    padLayout = padLayout,
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        if (!state.unsupported) SettingsFeedback(settingsViewModel, snackbar)
        ShowOnce(state.message, snackbar, viewModel::messageShown)
        ShowOnce(state.setupSaveError, snackbar, viewModel::setupSaveErrorShown)
        if (state.unsupported) {
            UnsupportedNotice(state, settingsViewModel)
        }
        if (state.settingsTooNew) {
            SettingsTooNewDialog(
                busy = state.busy,
                onReset = viewModel::resetTooNewSettings,
                error = state.settingsResetError,
            )
        }
        return
    }

    // Up from the moment it is asked for: until the controller is read it says so, so a press never
    // looks like it did nothing.
    if (testState.open || state.setupShown) {
        ControllerSetupOverlay(
            viewModel = viewModel,
            state = state,
            wizardState = wizardState,
            testState = testState,
            remapState = remapState,
            padLayout = padLayout,
        )
        return
    }

    val activity = LocalActivity.current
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
    val gamepad = LocalGamepadBridge.current
    DisposableEffect(gamepad, anchorFocus) {
        // Only seed the rail when the pane has no focus. Re-anchoring on every window-focus flicker
        // (common when a Bluetooth pad disconnects) yanks focus out of Controllers onto the rail,
        // where a stale button KeyUp can activate Dock.
        gamepad.onWindowFocused = {
            if (!screenHasFocus) {
                anchorFocus()
            }
        }
        onDispose { gamepad.onWindowFocused = null }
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

    // Also on a return to the app, and when the mapping screen closes.
    LifecycleResumeEffect(selectedTab) {
        if (selectedTab == RailTab.Dock || selectedTab == RailTab.Controllers) controllersViewModel.batteriesShown()
        onPauseOrDispose { }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            LeftRail(
                selected = selectedTab,
                onSelect = { railTab = it.name },
                tabFocus = tabFocus,
                // Closes the screen only: the supervisor service keeps forwarding.
                onExit = { activity?.finishAndRemoveTask() },
            )
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background),
            ) {
                when (selectedTab) {
                    RailTab.Dock ->
                        DockPane(
                            mirror = state,
                            dockPad = settingsState.dockPad,
                            onMaster = settingsViewModel::setMasterEnabled,
                            onDockController = viewModel::setDockController,
                            onOpenSetup = { wizardOpen = true },
                            onAddTile =
                                if (canAskToAddTile) {
                                    {
                                        askToAddTile(context) { added ->
                                            settingsViewModel.noteResult(
                                                if (added) tileAdded else tileNotAdded,
                                                isError = !added,
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                        )
                    RailTab.Gestures ->
                        GesturesPane(
                            mirror = state,
                            gestures = gestures,
                        )
                    RailTab.Controllers ->
                        ControllersScreen(
                            viewModel = controllersViewModel,
                            onMapButtons = viewModel::openControllerSetup,
                        )
                    RailTab.Extras ->
                        ExtrasTab(settingsState, busy = state.busy, settingsViewModel)
                    RailTab.Emulators ->
                        EmulatorsPane(
                            dockPad = settingsState.dockPad,
                            busy = state.busy,
                            onAddApp = settingsViewModel::addAutoCloseApp,
                            onToggleApp = settingsViewModel::toggleAutoCloseApp,
                            onRemoveApp = settingsViewModel::removeAutoCloseApp,
                        )
                    RailTab.Settings ->
                        SettingsPane(
                            mirror = state,
                            settingsViewModel = settingsViewModel,
                            onSelectBuiltIn = { device -> viewModel.selectInternalController(device) },
                        )
                    RailTab.Help -> HelpPane()
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (!state.unsupported) SettingsFeedback(settingsViewModel, snackbar)
    ShowOnce(state.message, snackbar, viewModel::messageShown)

    if (state.unsupported) {
        UnsupportedNotice(state, settingsViewModel)
    }

    if (state.settingsTooNew) {
        SettingsTooNewDialog(
            busy = state.busy,
            onReset = viewModel::resetTooNewSettings,
            error = state.settingsResetError,
        )
    }
}

@Composable
private fun ControllerSetupOverlay(
    viewModel: MirrorViewModel,
    state: MirrorUiState,
    wizardState: WizardUiState,
    testState: TestUiState,
    remapState: RemapUiState,
    padLayout: PadLayout,
) {
    LaunchedEffect(wizardState.saved) {
        if (wizardState.saved) viewModel.mappingSaved()
    }
    val bridge = LocalGamepadBridge.current
    LaunchedEffect(viewModel, bridge) { viewModel.rawNav.presses.collect { bridge.navigate?.invoke(it) } }
    val exitHold = viewModel.controllerTest.exitHold.collectAsStateWithLifecycle()
    ControllerSetupScreen(
        test = testState.copy(controllerName = state.setupName.ifBlank { testState.controllerName }),
        wizard = wizardState,
        remap = remapState,
        exitHold = { exitHold.value },
        layout = padLayout,
        faceSides = state.setupFaceLink.sides,
        faceLink = state.setupFaceLink,
        undocked = state.setupUndocked,
        disconnected = state.setupDisconnected,
        pads = state.setupPads,
        setupPlayer = state.setupPlayer,
        chosenPlayer = state.setupChosenPlayer,
        onSelectPad = viewModel::openControllerSetup,
        rearKeys = viewModel.hasRearKeys,
        actions =
            remember(viewModel) {
                ControllerSetupActions(
                    onMapAll = { viewModel.mapControls() },
                    onCancelMapping = { viewModel.cancelMapping() },
                    onPickRow = { viewModel.remapEditor.startPicking(it) },
                    onPick = { viewModel.remapEditor.pick(it) },
                    onCancelPick = { viewModel.remapEditor.cancelPicking() },
                    onClearRemap = { viewModel.remapEditor.clear(it) },
                    onPickPart = { viewModel.remapEditor.startPicking(it) },
                    onPreset = { viewModel.remapEditor.applyPreset(it) },
                    onResetToDefault = { viewModel.resetToDefault() },
                    onClose = { viewModel.closeControllerSetup() },
                    session =
                        SessionActions(
                            onLayout = { viewModel.padLayout.set(it) },
                            onTesting = { viewModel.setTesting(it) },
                            onNavigable = { viewModel.navigation.navigable(it) },
                            onShown = { viewModel.setSetupShown(it) },
                            onRename = { target, name -> viewModel.padNames.rename(target, name) },
                        ),
                    mapping =
                        MappingActions(
                            onPause = { viewModel.mappingWizard.pause() },
                            onResume = { viewModel.mappingWizard.resume() },
                            onSkip = { viewModel.mappingWizard.skip() },
                            onBack = { viewModel.mappingWizard.back() },
                            onRedo = { viewModel.mappingWizard.redo(it) },
                            onDone = { viewModel.mappingWizard.done() },
                            onKeepGoing = { viewModel.mappingWizard.keepGoing() },
                            onSave = { viewModel.mappingWizard.finishLeavingRest() },
                        ),
                )
            },
    )
}

/** Lets the activity have the controllers' face buttons read again, for as long as the app is up. */
@Composable
private fun FaceKeyReloads(
    viewModel: MirrorViewModel,
    settingsViewModel: SettingsViewModel,
) {
    val bridge = LocalGamepadBridge.current
    DisposableEffect(viewModel, bridge) {
        bridge.reloadFaceKeys = { viewModel.faceKeys.load(bridge.faceKeys) }
        bridge.reloadFaceKeys?.invoke()
        onDispose { bridge.reloadFaceKeys = null }
    }
    // A backup brings other button maps with it.
    LaunchedEffect(settingsViewModel, bridge) {
        settingsViewModel.backup.restored.collect { bridge.reloadFaceKeys?.invoke() }
    }
}

@Composable
private fun UnsupportedNotice(
    state: MirrorUiState,
    settingsViewModel: SettingsViewModel,
) {
    val settings by settingsViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    UnsupportedDeviceDialog(state.serviceStatus ?: PrivilegedServiceStatus.Absent) {
        ReportActions(
            settings = settings,
            onShare = { settingsViewModel.prepareShare { uri -> shareSettingsReport(context, uri) } },
            onSave = settingsViewModel::saveToDownloads,
        )
    }
}
