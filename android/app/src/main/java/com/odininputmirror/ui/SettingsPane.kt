package com.odininputmirror.ui

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.R
import com.odininputmirror.data.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsPane(
    mirror: MirrorUiState,
    settingsViewModel: SettingsViewModel,
    onOpenMapping: () -> Unit,
    onOpenBuiltInPicker: () -> Unit,
) {
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    val dockPad = state.dockPad
    val context = LocalContext.current
    val notificationSettingsFailed = stringResource(R.string.settings_could_not_open_notification_settings)

    var notifications by remember { mutableStateOf<AppNotificationState?>(null) }
    var notificationRead by remember { mutableIntStateOf(0) }
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { notificationRead++ }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) notificationRead++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notificationRead) {
        notifications = withContext(Dispatchers.IO) { readAppNotificationState(context) }
    }

    var helpAction by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    // Toast once per result — same pattern as MainActivity / supervisor; no notification permission.
    LaunchedEffect(state.result) {
        val result = state.result ?: return@LaunchedEffect
        Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(state.working) {
        if (!state.working) helpAction = null
    }

    val canMap = mirror.externalDevice?.mappingKey != null
    val canPickBuiltIn = !mirror.busy && !mirror.autoMirrorEnabled
    val rumblePrefOn = dockPad.rumbleEnabled
    val canTestRumble = dockPad.masterEnabled && rumblePrefOn && mirror.enabled
    val notifAllowed = notifications == AppNotificationState.Allowed

    PaneColumn {
        SectionHeader(
            stringResource(R.string.settings_controls),
            stringResource(R.string.settings_mapping_and_built_in_controller),
        )
        ActionRow(
            title = stringResource(R.string.settings_map_controls),
            description =
                if (canMap) {
                    stringResource(R.string.settings_change_button_mapping_for_the)
                } else {
                    stringResource(R.string.settings_please_assign_a_controller_first)
                },
        ) {
            RowAction(
                stringResource(R.string.settings_set_up),
                onClick = onOpenMapping,
                enabled = canMap,
                accent = true,
            )
        }
        ActionRow(
            title = stringResource(R.string.settings_built_in_controller),
            description =
                if (mirror.autoMirrorEnabled) {
                    stringResource(R.string.settings_turn_off_automatic_forwarding_on)
                } else {
                    stringResource(R.string.settings_choose_this_handheld_s_default)
                },
        ) {
            RowAction(stringResource(R.string.settings_choose), onClick = onOpenBuiltInPicker, enabled = canPickBuiltIn)
        }

        SectionHeader(
            stringResource(R.string.settings_rumble),
            stringResource(R.string.settings_vibration_while_the_assigned_controller),
        )
        SettingRow(
            title = stringResource(R.string.settings_forward_rumble),
            description = stringResource(R.string.settings_send_vibration_to_the_external),
            checked = dockPad.rumbleEnabled,
            enabled = dockPad.masterEnabled,
            onCheckedChange = settingsViewModel::setRumbleEnabled,
        )
        NumberValueRow(
            title = stringResource(R.string.settings_strength),
            description = stringResource(R.string.settings_how_hard_the_pulse_is),
            value = dockPad.rumbleStrength.toLong(),
            disabled = !dockPad.masterEnabled,
            onChange = { settingsViewModel.setRumbleStrength(it.toInt().coerceIn(0, 100)) },
            maxDigits = 3,
            maxValue = 100L,
        )
        ActionRow(
            title = stringResource(R.string.settings_test_rumble),
            description =
                if (canTestRumble) {
                    stringResource(R.string.settings_send_a_short_pulse_to)
                } else if (!rumblePrefOn) {
                    stringResource(R.string.settings_turn_on_forward_rumble_first)
                } else if (!mirror.enabled) {
                    stringResource(R.string.settings_works_while_forwarding_is_running)
                } else {
                    stringResource(R.string.settings_turn_on_rp6_dock_doctor)
                },
        ) {
            RowAction(stringResource(R.string.settings_test), onClick = {
                settingsViewModel.testRumble()
            }, enabled = canTestRumble, accent = true)
        }

        SectionHeader(
            stringResource(R.string.settings_notifications),
            stringResource(R.string.settings_keeps_the_supervisor_alive_in),
        )
        SettingRow(
            title = stringResource(R.string.settings_status_notification),
            description = stringResource(R.string.settings_allow_the_status_notification_or),
            checked = notifAllowed,
            enabled = notifications != null,
            onCheckedChange = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    if (!openAppNotificationSettings(context, "SettingsPane")) {
                        settingsViewModel.noteFailure(notificationSettingsFailed)
                    }
                }
            },
        )

        SectionHeader(
            stringResource(R.string.app_rail_help),
            stringResource(R.string.settings_export_logs_if_something_breaks),
        )
        ActionRow(
            title = stringResource(R.string.settings_share_diagnostics),
            description = stringResource(R.string.settings_package_a_report_to_attach),
        ) {
            RowAction(
                stringResource(R.string.settings_share),
                onClick = {
                    helpAction = "share"
                    settingsViewModel.prepareShare { uri -> shareSettingsReport(context, uri) }
                },
                accent = true,
                enabled = !state.working,
                loading = state.working && helpAction == "share",
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ActionRow(
                title = stringResource(R.string.settings_save_diagnostics),
                description = stringResource(R.string.settings_save_the_report_under_downloads),
            ) {
                RowAction(
                    stringResource(R.string.settings_save),
                    onClick = {
                        helpAction = "save"
                        settingsViewModel.saveToDownloads()
                    },
                    enabled = !state.working,
                    loading = state.working && helpAction == "save",
                )
            }
        }
        ActionRow(
            title = stringResource(R.string.settings_clear_logs),
            description = stringResource(R.string.settings_empty_the_log_before_reproducing),
        ) {
            RowAction(
                stringResource(R.string.settings_clear),
                onClick = {
                    helpAction = "clear"
                    settingsViewModel.clearLogs()
                },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "clear",
            )
        }

        SectionHeader(
            stringResource(R.string.settings_maintenance),
            stringResource(R.string.settings_undo_system_changes_or_return),
        )
        ActionRow(
            title = stringResource(R.string.settings_restore_stock),
            description = stringResource(R.string.settings_turn_off_and_undo_every),
        ) {
            RowAction(
                stringResource(R.string.settings_restore),
                onClick = { confirmRestore = true },
                enabled = !state.working,
                loading = state.working && helpAction == "restore",
            )
        }
        ActionRow(
            title = stringResource(R.string.settings_reset_rp6_dock_doctor),
            description =
                stringResource(R.string.settings_restore_stock_then_clear_settings),
        ) {
            RowAction(
                stringResource(R.string.settings_reset),
                onClick = { confirmReset = true },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "reset",
            )
        }
    }

    if (confirmRestore) {
        SettingsDialog(
            title = stringResource(R.string.settings_restore_stock_confirm_title),
            body =
                stringResource(R.string.settings_this_turns_rp6_dock_doctor),
            onDismiss = { if (!state.working) confirmRestore = false },
        ) {
            SettingsButton(stringResource(R.string.settings_cancel), MaterialTheme.colorScheme.surface, onClick = {
                confirmRestore =
                    false
            })
            SettingsButton(
                stringResource(R.string.settings_restore),
                MaterialTheme.colorScheme.errorContainer,
                onClick = {
                    helpAction = "restore"
                    confirmRestore = false
                    settingsViewModel.restoreStock()
                },
            )
        }
    }

    state.restoreReport?.let { report ->
        val stepDone = stringResource(R.string.settings_restore_step_done)
        val stepFailed = stringResource(R.string.settings_restore_step_failed)
        val runAgain = stringResource(R.string.settings_restore_run_again)
        SettingsDialog(
            title =
                if (report.ok) {
                    stringResource(
                        R.string.settings_stock_restored,
                    )
                } else {
                    stringResource(R.string.settings_restore_stock_did_not_finish)
                },
            body =
                report.steps.joinToString("\n") { step ->
                    (if (step.ok) stepDone else stepFailed).format(step.name, step.detail)
                } + if (report.ok) "" else "\n\n$runAgain",
            onDismiss = settingsViewModel::dismissRestoreReport,
        ) {
            SettingsButton(
                stringResource(R.string.settings_done),
                MaterialTheme.colorScheme.surface,
                onClick = settingsViewModel::dismissRestoreReport,
            )
        }
    }

    if (confirmReset) {
        SettingsDialog(
            title = stringResource(R.string.settings_reset_confirm_title),
            body =
                stringResource(R.string.settings_this_restores_stock_then_restores),
            onDismiss = { if (!state.working) confirmReset = false },
        ) {
            SettingsButton(stringResource(R.string.settings_cancel), MaterialTheme.colorScheme.surface, onClick = {
                confirmReset =
                    false
            })
            SettingsButton(
                stringResource(R.string.settings_reset),
                MaterialTheme.colorScheme.errorContainer,
                onClick = {
                    helpAction = "reset"
                    settingsViewModel.resetProduct { confirmReset = false }
                },
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                content = buttons,
            )
        }
    }
}

private fun shareSettingsReport(
    context: Context,
    uri: Uri,
): Boolean {
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_diagnostics_subject))
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    return runCatching {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_share_diagnostics)))
    }.onFailure { AppLog.w(SETTINGS_PANE_TAG, "Could not open the share sheet", it) }
        .isSuccess
}

private const val SETTINGS_PANE_TAG = "SettingsPane"
