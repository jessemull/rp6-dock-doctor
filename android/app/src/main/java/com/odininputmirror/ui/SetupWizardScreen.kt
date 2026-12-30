package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odininputmirror.R
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Skippable first-run setup. Reuses the same notification and play-with settings as the rail.
 * [onFinished] is the finish step's Done, which turns RP6 Dock Doctor on; [onSkip] leaves it on or off
 * as it is, which on a first run is on.
 */
@Composable
internal fun SetupWizardScreen(
    returningUser: Boolean,
    mirror: MirrorUiState,
    onDockController: (DockController) -> Unit,
    gestures: GestureActions,
    controllersViewModel: ControllersViewModel,
    onMapButtons: (Int) -> Unit,
    /** Mapping is up on top of setup; leave focus and Back to that screen. */
    covered: Boolean = false,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
    onNotificationSettingsFailed: () -> Unit = {},
) {
    val serviceStatus = mirror.serviceStatus
    var savedStep by rememberSaveable { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    val leaveLabel =
        if (returningUser) {
            stringResource(
                R.string.settings_cancel,
            )
        } else {
            stringResource(R.string.setup_wizard_skip)
        }
    val requestLeave = { confirmLeave = true }
    BackHandler(enabled = !covered) {
        if (savedStep > 0) savedStep-- else requestLeave()
    }

    val titles =
        listOf(
            if (returningUser) {
                stringResource(
                    R.string.setup_wizard_review_setup,
                )
            } else {
                stringResource(R.string.setup_wizard_welcome)
            },
            stringResource(R.string.dock_dock_options),
            stringResource(R.string.app_rail_gestures),
            stringResource(R.string.app_rail_controllers),
        )
    val descriptions =
        listOf(
            stringResource(R.string.setup_wizard_dock_a_display_and_keep),
            stringResource(R.string.dock_core_controls_for_docked_play),
            stringResource(R.string.gestures_shortcuts_on_the_forwarded_controller),
            stringResource(R.string.setup_wizard_controllers_then_done),
        )
    val stepCount = titles.size
    val controllersStep = stepCount - 1
    // A restored step can be out of range.
    val step = savedStep.coerceIn(0, controllersStep)

    val context = LocalContext.current
    var notifState by remember { mutableStateOf<AppNotificationState?>(null) }
    var notifRead by remember { mutableIntStateOf(0) }
    val requestNotifications =
        rememberNotificationSettings(
            logTag = "SetupWizard",
            onFailed = onNotificationSettingsFailed,
        )
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) notifRead++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notifRead) {
        notifState = withContext(Dispatchers.IO) { readAppNotificationState(context) }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    // The rail's focus seeding does not run behind the wizard, and a pad's D-pad (injected key taps)
    // cannot leave touch mode on its own, so without a seed nothing ever takes focus.
    val primaryShown = step != 0 || serviceStatus == PrivilegedServiceStatus.Available
    val primaryFocus = remember { FocusRequester() }
    val leaveFocus = remember { FocusRequester() }
    // The Options step's last row, which the buttons below walk back up to.
    val lastRowFocus = remember { FocusRequester() }
    val optionsStep = step == OPTIONS_STEP
    val buttonsUp = if (optionsStep) Modifier.focusProperties { up = lastRowFocus } else Modifier
    var wizardHasFocus by remember { mutableStateOf(false) }
    var primaryHasFocus by remember { mutableStateOf(false) }
    // The page the focus was last put on.
    var seededStep by remember { mutableIntStateOf(-1) }
    val primary = Modifier.focusRequester(primaryFocus).onFocusChanged { primaryHasFocus = it.isFocused }
    val inputModeManager = LocalInputModeManager.current
    val seedFocus: () -> Unit = {
        inputModeManager.requestInputMode(InputMode.Keyboard)
        runCatching { (if (primaryShown) primaryFocus else leaveFocus).requestFocus() }
    }
    val gamepad = LocalGamepadBridge.current
    DisposableEffect(gamepad, primaryShown, covered) {
        val hook = { if (!covered && !wizardHasFocus) seedFocus() }
        gamepad.onWindowFocused = hook
        onDispose { if (gamepad.onWindowFocused === hook) gamepad.onWindowFocused = null }
    }
    LaunchedEffect(step, primaryShown, covered) {
        if (covered) return@LaunchedEffect
        // A new page starts on its primary button. The button that was pressed to get here may be
        // gone, leaving the focus on the first one, or still be there, as Back is.
        val pageChanged = seededStep != step
        repeat(FOCUS_SEED_TRIES) {
            if (!pageChanged && wizardHasFocus) return@LaunchedEffect
            seedFocus()
            delay(FOCUS_SEED_DELAY_MS)
            // Until the service answers, the first page has only the leave button. The page is not
            // counted as started, so the primary button takes the focus when it appears.
            if (!primaryShown && wizardHasFocus) return@LaunchedEffect
            if (primaryShown && primaryHasFocus) {
                seededStep = step
                return@LaunchedEffect
            }
        }
    }

    Column(
        modifier =
            Modifier
                .testTag(TestIds.wizardStep(step))
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onFocusChanged { wizardHasFocus = it.hasFocus }
                // Under the mapping screen the wizard is still here, and a D-pad must not walk into it.
                .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
                .focusGroup()
                .padding(start = 24.dp, top = 15.dp, end = 24.dp, bottom = 16.dp),
    ) {
        WizardStepHeader(
            title = titles[step],
            description = descriptions[step],
            // Welcome is the intro, so the count starts on the first page that asks something.
            step = step,
            stepCount = stepCount - 1,
        )
        Spacer(Modifier.height(10.dp))

        if (step == controllersStep) {
            ControllersScreen(
                viewModel = controllersViewModel,
                showHeader = false,
                onMapButtons = onMapButtons,
                promptToMap = true,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
            )
        } else {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll),
            ) {
                when (step) {
                    0 -> WelcomeStep(serviceStatus)
                    GESTURES_STEP -> GestureSettings(mirror, gestures)
                    else ->
                        OptionsStep(
                            notifState = notifState,
                            onNotifications = requestNotifications,
                            dockController = mirror.dockController,
                            busy = mirror.busy,
                            onDockController = onDockController,
                            lastRowFocus = lastRowFocus,
                            belowFocus = primaryFocus,
                        )
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsButton(
                leaveLabel,
                ButtonKind.Plain,
                onClick = requestLeave,
                modifier = buttonsUp.focusRequester(leaveFocus).testTag(TestIds.WIZARD_LEAVE),
            )
            Spacer(Modifier.weight(1f))
            if (step > 0) {
                SettingsButton(
                    stringResource(R.string.help_back),
                    ButtonKind.Plain,
                    onClick = { savedStep = step - 1 },
                    modifier = buttonsUp.testTag(TestIds.WIZARD_BACK),
                )
            }
            when (step) {
                controllersStep ->
                    SettingsButton(
                        stringResource(R.string.settings_done),
                        ButtonKind.Primary,
                        onClick = onFinished,
                        modifier = primary.testTag(TestIds.WIZARD_DONE),
                    )
                // Nothing works without the privileged service, so setup does not go on past it.
                0 ->
                    if (serviceStatus == PrivilegedServiceStatus.Available) {
                        SettingsButton(
                            stringResource(
                                R.string.setup_wizard_get_started,
                            ),
                            ButtonKind.Primary,
                            onClick = { savedStep = step + 1 },
                            modifier = primary.testTag(TestIds.WIZARD_NEXT),
                        )
                    }
                else ->
                    SettingsButton(
                        stringResource(
                            R.string.setup_wizard_next,
                        ),
                        ButtonKind.Primary,
                        onClick = { savedStep = step + 1 },
                        modifier = buttonsUp.then(primary).testTag(TestIds.WIZARD_NEXT),
                    )
            }
        }
    }

    if (confirmLeave) {
        WizardLeaveConfirmDialog(
            onStay = { confirmLeave = false },
            onLeave = {
                confirmLeave = false
                onSkip()
            },
        )
    }
}

private const val OPTIONS_STEP = 1
private const val GESTURES_STEP = 2
private const val FOCUS_SEED_TRIES = 8
private const val FOCUS_SEED_DELAY_MS = 40L

@Composable
private fun WizardLeaveConfirmDialog(
    onStay: () -> Unit,
    onLeave: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Dialog(onDismissRequest = onStay) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.DIALOG_LEAVE_SETUP)
                    .padFaceKeys()
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                stringResource(R.string.setup_wizard_leave_setup),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.setup_wizard_settings_you_already_changed_are),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                // The confirming action goes on the right, as in every confirmation dialog.
                SettingsButton(
                    stringResource(R.string.setup_wizard_stay),
                    ButtonKind.Plain,
                    onClick = onStay,
                    modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
                )
                SettingsButton(
                    stringResource(R.string.setup_wizard_leave),
                    ButtonKind.Primary,
                    onClick = onLeave,
                    modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
                )
            }
        }
    }
}

/** Title and description like every tab's header, with the count and dots on the right after Welcome. */
@Composable
private fun WizardStepHeader(
    title: String,
    description: String,
    step: Int,
    stepCount: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SectionHeader(title, description)
        }
        if (step > 0) {
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.setup_wizard_step_of, step, stepCount),
                    color = MaterialTheme.dockColors.textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 14.sp,
                )
                WizardProgressDots(step = step - 1, total = stepCount)
            }
        }
    }
}

@Composable
private fun WizardProgressDots(
    step: Int,
    total: Int,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val active = i == step
            val done = i < step
            Box(
                modifier =
                    Modifier
                        .height(6.dp)
                        .width(if (active) 18.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> MaterialTheme.dockColors.highlight
                                done -> MaterialTheme.dockColors.highlight.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outline
                            },
                        ),
            )
        }
    }
}
