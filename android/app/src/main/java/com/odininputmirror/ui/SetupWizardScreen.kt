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
            stringResource(R.string.settings_notifications),
            stringResource(R.string.setup_wizard_when_docked),
            stringResource(R.string.app_rail_controllers),
            stringResource(R.string.setup_wizard_you_are_set),
        )
    val descriptions =
        listOf(
            stringResource(R.string.setup_wizard_dock_a_display_and_keep),
            stringResource(R.string.setup_wizard_rp6_dock_doctor_uses_a),
            stringResource(R.string.setup_wizard_when_an_hdmi_display_connects),
            stringResource(R.string.setup_wizard_assign_connected_controllers_to_controller),
            stringResource(R.string.setup_wizard_finish_body),
        )
    val stepCount = titles.size
    val controllersStep = stepCount - 2
    val finishStep = stepCount - 1
    if (step >= stepCount) step = finishStep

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
            step = step,
            stepCount = stepCount,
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
                when (step) {
                    0 -> WelcomeStep(serviceStatus)
                    finishStep -> FinishStep()
                    1 ->
                        NotificationsStep(
                            state = notifState,
                            onEnable = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openAppNotificationSettings(context, "SetupWizard")
                                }
                            },
                        )
                    else ->
                        PlayWithStep(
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
                finishStep ->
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

/** Title and one-line description like every tab's header, with the step count and dots on the right. */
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
        Row(
            modifier = Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.setup_wizard_step_of, step + 1, stepCount),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 14.sp,
            )
            WizardProgressDots(step = step, total = stepCount)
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
                                active -> MaterialTheme.colorScheme.primary
                                done -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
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
        InfoRow(
            stringResource(R.string.settings_notifications),
            stringResource(R.string.setup_wizard_covers_notifications),
        )
        SettingsGroupDivider()
        InfoRow(
            stringResource(R.string.setup_wizard_when_docked),
            stringResource(R.string.setup_wizard_covers_when_docked),
        )
        SettingsGroupDivider()
        InfoRow(
            stringResource(R.string.app_rail_controllers),
            stringResource(R.string.setup_wizard_covers_controllers),
        )
    }
}

@Composable
private fun NotificationsStep(
    state: AppNotificationState?,
    onEnable: () -> Unit,
) {
    val (stateLabel, tone) =
        when (state) {
            null -> stringResource(R.string.setup_wizard_checking) to StatusTone.Busy
            AppNotificationState.Allowed -> stringResource(R.string.setup_wizard_allowed) to StatusTone.Good
            AppNotificationState.NotGranted -> stringResource(R.string.setup_wizard_not_allowed) to StatusTone.Wait
            AppNotificationState.TurnedOff -> stringResource(R.string.setup_wizard_turned_off) to StatusTone.Wait
        }
    SettingsGroup {
        ActionRow(
            title = stringResource(R.string.settings_status_notification),
            description = stringResource(R.string.setup_wizard_notifications_later),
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
                    if (state == AppNotificationState.Allowed) {
                        R.string.setup_wizard_turn_off
                    } else {
                        R.string.setup_wizard_turn_on
                    },
                ),
                onClick = onEnable,
            )
        }
    }
}

@Composable
private fun PlayWithStep(
    dockController: DockController,
    busy: Boolean,
    onDockController: (DockController) -> Unit,
) {
    SettingsGroup {
        SettingRow(
            title = stringResource(R.string.dock_use_retroid_controls_when_docked),
            description = stringResource(R.string.dock_use_retroid_controls_when_docked_description),
            checked = dockController == DockController.BuiltIn,
            enabled = !busy,
            onCheckedChange = { useRetroid ->
                onDockController(if (useRetroid) DockController.BuiltIn else DockController.External)
            },
        )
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
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(tone, 10.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun FinishStep() {
    val context = LocalContext.current
    var tileAnswer by remember { mutableStateOf<Boolean?>(null) }
    SettingsGroup {
        if (canAskToAddTile) {
            ActionRow(
                title = stringResource(R.string.dock_quick_settings_tile),
                description =
                    tileAnswer?.let { added ->
                        stringResource(if (added) R.string.dock_tile_added else R.string.dock_tile_not_added)
                    } ?: stringResource(R.string.setup_wizard_finish_switch_note),
            ) {
                RowAction(
                    stringResource(R.string.dock_add_tile),
                    onClick = { askToAddTile(context) { tileAnswer = it } },
                )
            }
        } else {
            InfoRow(
                stringResource(R.string.setup_wizard_switch_for_one_dock),
                stringResource(R.string.setup_wizard_finish_switch_note),
            )
        }
        SettingsGroupDivider()
        InfoRow(
            stringResource(R.string.setup_wizard_wrong_buttons),
            stringResource(R.string.setup_wizard_finish_test_buttons_note),
        )
    }
}

@Composable
private fun InfoRow(
    title: String,
    description: String,
) {
    ActionRow(title = title, description = description) {}
}
