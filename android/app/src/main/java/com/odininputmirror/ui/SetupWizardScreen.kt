package com.odininputmirror.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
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
import kotlinx.coroutines.withContext

/**
 * Skippable first-run setup. Reuses the same notification and play-with settings as the rail.
 * [onFinished] is the finish step's Done, which turns RP6 Dock Doctor on; [onSkip] changes nothing.
 */
@Composable
fun SetupWizardScreen(
    returningUser: Boolean,
    serviceStatus: PrivilegedServiceStatus?,
    dockController: DockController,
    busy: Boolean,
    onDockController: (DockController) -> Unit,
    controllersViewModel: ControllersViewModel,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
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
    BackHandler {
        if (step > 0) step-- else requestLeave()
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
            stringResource(R.string.app_rail_controllers),
        )
    val descriptions =
        listOf(
            stringResource(R.string.setup_wizard_dock_a_display_and_keep),
            stringResource(R.string.dock_core_controls_for_docked_play),
            stringResource(R.string.setup_wizard_controllers_then_done),
        )
    val stepCount = titles.size
    val controllersStep = stepCount - 1
    if (step >= stepCount) step = controllersStep

    val context = LocalContext.current
    var notifState by remember { mutableStateOf<AppNotificationState?>(null) }
    var notifRead by remember { mutableIntStateOf(0) }
    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { notifRead++ }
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

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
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
                embedded = true,
                showHeader = false,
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
                if (step == 0) {
                    WelcomeStep(serviceStatus)
                } else {
                    OptionsStep(
                        notifState = notifState,
                        onNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openAppNotificationSettings(context, "SetupWizard")
                            }
                        },
                        dockController = dockController,
                        busy = busy,
                        onDockController = onDockController,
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
            SettingsButton(leaveLabel, MaterialTheme.colorScheme.surface, onClick = requestLeave)
            Spacer(Modifier.weight(1f))
            if (step > 0) {
                SettingsButton(
                    stringResource(R.string.help_back),
                    MaterialTheme.colorScheme.surface,
                    onClick = { step-- },
                )
            }
            when (step) {
                controllersStep ->
                    SettingsButton(
                        stringResource(R.string.settings_done),
                        MaterialTheme.colorScheme.primaryContainer,
                        onClick = onFinished,
                    )
                // Nothing works without the privileged service, so setup does not go on past it.
                0 ->
                    if (serviceStatus == PrivilegedServiceStatus.Available) {
                        SettingsButton(
                            stringResource(
                                R.string.setup_wizard_get_started,
                            ),
                            MaterialTheme.colorScheme.primaryContainer,
                            onClick = {
                                step++
                            },
                        )
                    }
                else ->
                    SettingsButton(
                        stringResource(
                            R.string.setup_wizard_next,
                        ),
                        MaterialTheme.colorScheme.primaryContainer,
                        onClick = {
                            step++
                        },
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
                    MaterialTheme.colorScheme.surface,
                    onClick = onStay,
                )
                SettingsButton(
                    stringResource(R.string.setup_wizard_leave),
                    MaterialTheme.colorScheme.primaryContainer,
                    onClick = onLeave,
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

@Composable
private fun WelcomeStep(serviceStatus: PrivilegedServiceStatus?) {
    SettingsGroup {
        DeviceStatusRow(serviceStatus)
        SettingsGroupDivider()
        WizardListRow(
            leading = { StepNumber(1) },
            title = stringResource(R.string.dock_dock_options),
            description = stringResource(R.string.setup_wizard_covers_options),
        )
        SettingsGroupDivider()
        WizardListRow(
            leading = { StepNumber(2) },
            title = stringResource(R.string.app_rail_controllers),
            description = stringResource(R.string.setup_wizard_covers_controllers),
        )
    }
}

@Composable
private fun OptionsStep(
    notifState: AppNotificationState?,
    onNotifications: () -> Unit,
    dockController: DockController,
    busy: Boolean,
    onDockController: (DockController) -> Unit,
) {
    val context = LocalContext.current
    var tileAnswer by remember { mutableStateOf<Boolean?>(null) }
    val (stateLabel, tone) =
        when (notifState) {
            null -> stringResource(R.string.setup_wizard_checking) to StatusTone.Busy
            AppNotificationState.Allowed -> stringResource(R.string.setup_wizard_allowed) to StatusTone.Good
            AppNotificationState.NotGranted -> stringResource(R.string.setup_wizard_not_allowed) to StatusTone.Wait
            AppNotificationState.TurnedOff -> stringResource(R.string.setup_wizard_turned_off) to StatusTone.Wait
        }
    SettingsGroup {
        ActionRow(
            title = stringResource(R.string.settings_status_notification),
            description = stringResource(R.string.settings_allow_the_status_notification_or),
        ) {
            StatusDot(tone, 8.dp)
            Text(
                stateLabel.removeSuffix("…"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp,
                modifier = Modifier.padding(end = 8.dp),
            )
            RowAction(
                stringResource(
                    if (notifState == AppNotificationState.Allowed) {
                        R.string.setup_wizard_turn_off
                    } else {
                        R.string.setup_wizard_turn_on
                    },
                ),
                onClick = onNotifications,
            )
        }
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.dock_use_retroid_controls_when_docked),
            description = stringResource(R.string.dock_use_retroid_controls_when_docked_description),
            checked = dockController == DockController.BuiltIn,
            enabled = !busy,
            onCheckedChange = { useRetroid ->
                onDockController(if (useRetroid) DockController.BuiltIn else DockController.External)
            },
        )
        if (canAskToAddTile) {
            SettingsGroupDivider()
            ActionRow(
                title = stringResource(R.string.dock_quick_settings_tile),
                description =
                    tileAnswer?.let { added ->
                        stringResource(if (added) R.string.dock_tile_added else R.string.dock_tile_not_added)
                    } ?: stringResource(R.string.dock_quick_settings_tile_description),
            ) {
                RowAction(
                    stringResource(R.string.dock_add_tile),
                    onClick = { askToAddTile(context) { tileAnswer = it } },
                )
            }
        }
    }
}

/** The first screen's probe: whether the firmware's privileged service works for this app. */
@Composable
private fun DeviceStatusRow(status: PrivilegedServiceStatus?) {
    val (title, body, tone) =
        when (status) {
            null ->
                Triple(
                    stringResource(R.string.setup_wizard_checking_this_device),
                    stringResource(R.string.setup_wizard_checking_this_device_body),
                    StatusTone.Busy,
                )
            PrivilegedServiceStatus.Available ->
                Triple(
                    stringResource(R.string.setup_wizard_device_ready),
                    stringResource(R.string.setup_wizard_device_ready_body),
                    StatusTone.Good,
                )
            PrivilegedServiceStatus.AccessDenied ->
                Triple(
                    stringResource(R.string.mirror_access_denied),
                    status.userMessage(LocalContext.current),
                    StatusTone.Bad,
                )
            PrivilegedServiceStatus.Unresponsive ->
                Triple(
                    stringResource(R.string.mirror_service_not_responding),
                    status.userMessage(LocalContext.current),
                    StatusTone.Bad,
                )
            PrivilegedServiceStatus.Absent ->
                Triple(
                    stringResource(R.string.mirror_unsupported_device),
                    status.userMessage(LocalContext.current),
                    StatusTone.Bad,
                )
        }
    WizardListRow(leading = { StatusDot(tone, 10.dp) }, title = title, description = body)
}

/**
 * A row whose marker lines up with the title, like the Dock status headline, with the description
 * starting under the title rather than under the marker.
 */
@Composable
private fun WizardListRow(
    leading: @Composable () -> Unit,
    title: String,
    description: String,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(WizardMarker), contentAlignment = Alignment.Center) { leading() }
            Spacer(Modifier.width(WizardMarkerGap))
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
        }
        Text(
            description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = WizardMarker + WizardMarkerGap),
        )
    }
}

@Composable
private fun StepNumber(number: Int) {
    Box(
        modifier =
            Modifier
                .size(WizardMarker)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            style =
                TextStyle(
                    lineHeight = 12.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
        )
    }
}

private val WizardMarker = 20.dp
private val WizardMarkerGap = 10.dp
