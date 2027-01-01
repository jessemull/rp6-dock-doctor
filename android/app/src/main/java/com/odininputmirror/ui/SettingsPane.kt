package com.odininputmirror.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.label
import com.odininputmirror.text
import com.odininputmirror.ui.profile.AnchorFocus
import com.odininputmirror.ui.profile.FocusAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsPane(
    mirror: MirrorUiState,
    settingsViewModel: SettingsViewModel,
    onSelectBuiltIn: (ControllerDevice?) -> Unit,
) {
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationSettingsFailed = stringResource(R.string.settings_could_not_open_notification_settings)

    var notifications by remember { mutableStateOf<AppNotificationState?>(null) }
    var notificationRead by remember { mutableIntStateOf(0) }
    val requestNotifications =
        rememberNotificationSettings(
            logTag = SETTINGS_PANE_TAG,
            onFailed = { settingsViewModel.noteResult(notificationSettingsFailed, isError = true) },
        )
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
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(state.working) {
        if (!state.working) helpAction = null
    }

    val canPickBuiltIn = !mirror.busy
    val notifAllowed = notifications == AppNotificationState.Allowed

    var showLicenses by rememberSaveable { mutableStateOf(false) }
    var returnToLicenses by rememberSaveable { mutableStateOf(false) }
    if (showLicenses) {
        LicensesPage(onBack = { showLicenses = false })
        return
    }
    val licensesAnchor = remember { FocusAnchor() }
    AnchorFocus(licensesAnchor, key = returnToLicenses, enabled = returnToLicenses)

    PaneColumn {
        SectionHeader(
            stringResource(R.string.settings_notifications),
            stringResource(R.string.settings_keeps_the_supervisor_alive_in),
        )
        SettingsGroup {
            SettingRow(
                title = stringResource(R.string.settings_status_notification),
                description = stringResource(R.string.settings_allow_the_status_notification_or),
                checked = notifAllowed,
                enabled = notifications != null,
                onCheckedChange = { requestNotifications() },
                modifier = Modifier.testTag(TestIds.NOTIFICATIONS),
            )
        }

        SectionHeader(
            stringResource(R.string.settings_advanced),
            stringResource(R.string.settings_advanced_description),
            spaced = true,
        )
        AdvancedSettings(state, busy = mirror.busy, settingsViewModel)

        SectionHeader(
            stringResource(R.string.settings_troubleshooting),
            stringResource(R.string.settings_export_logs_if_something_breaks),
            spaced = true,
        )
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.settings_built_in_controller),
                description = stringResource(R.string.settings_choose_this_handheld_s_default),
            ) {
                BuiltInControllerSelect(
                    choices = builtInControllerChoices(mirror.devices, mirror.forwardedPaths),
                    selectedGuid = mirror.manualInternalGuid,
                    selectedId = mirror.manualInternalId,
                    enabled = canPickBuiltIn,
                    onSelect = onSelectBuiltIn,
                )
            }
            SettingsGroupDivider()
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
                    enabled = !state.working,
                    loading = state.working && helpAction == "share",
                    modifier = Modifier.testTag(TestIds.SHARE_REPORT),
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                SettingsGroupDivider()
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
                        modifier = Modifier.testTag(TestIds.SAVE_REPORT),
                    )
                }
            }
            SettingsGroupDivider()
            ActionRow(
                title = stringResource(R.string.settings_clear_logs),
                description = stringResource(R.string.settings_empty_the_log_before_reproducing),
            ) {
                RowAction(
                    stringResource(R.string.settings_clear),
                    onClick = { confirmClear = true },
                    danger = true,
                    enabled = !state.working,
                    loading = state.working && helpAction == "clear",
                    modifier = Modifier.testTag(TestIds.CLEAR_LOGS),
                )
            }
            SettingsGroupDivider()
            ActionRow(
                title = stringResource(R.string.settings_reset_rp6_dock_doctor),
                description = stringResource(R.string.settings_restore_stock_then_clear_settings),
            ) {
                RowAction(
                    stringResource(R.string.settings_reset),
                    onClick = { confirmReset = true },
                    danger = true,
                    enabled = !state.working,
                    loading = state.working && helpAction == "reset",
                    modifier = Modifier.testTag(TestIds.RESET_APP),
                )
            }
        }

        SectionHeader(
            stringResource(R.string.settings_about),
            stringResource(R.string.settings_about_description),
            spaced = true,
        )
        SettingsGroup {
            HelpTopicRow(
                label = stringResource(R.string.settings_licenses),
                anchor = if (returnToLicenses) licensesAnchor else null,
                modifier = Modifier.testTag(TestIds.LICENSES),
                onFocused = if (returnToLicenses) ({ returnToLicenses = false }) else null,
            ) {
                returnToLicenses = true
                showLicenses = true
            }
        }
    }

    if (confirmClear) {
        SettingsDialog(
            title = stringResource(R.string.settings_clear_logs_confirm_title),
            body = stringResource(R.string.settings_clear_logs_confirm_body),
            onDismiss = { confirmClear = false },
            tag = TestIds.DIALOG_CLEAR_LOGS,
        ) {
            SettingsButton(
                stringResource(R.string.settings_cancel),
                ButtonKind.Plain,
                onClick = { confirmClear = false },
                modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
            )
            SettingsButton(
                stringResource(R.string.settings_clear),
                ButtonKind.Danger,
                onClick = {
                    confirmClear = false
                    helpAction = "clear"
                    settingsViewModel.clearLogs()
                },
                modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
            )
        }
    }

    if (confirmReset) {
        val resetting = state.working && helpAction == "reset"
        // An earlier dialog's failure is not this one's.
        var tried by remember { mutableStateOf(false) }
        val gamepad = LocalGamepadBridge.current
        SettingsDialog(
            title = stringResource(R.string.settings_reset_confirm_title),
            // The snackbar is behind the dialog, so progress and failure are said in it.
            body =
                when {
                    resetting -> stringResource(R.string.settings_resetting)
                    tried && state.resetError != null -> state.resetError.orEmpty()
                    else -> stringResource(R.string.settings_this_restores_stock_then_restores)
                },
            onDismiss = { if (!state.working) confirmReset = false },
            tag = TestIds.DIALOG_RESET,
        ) {
            SettingsButton(
                stringResource(R.string.settings_cancel),
                ButtonKind.Plain,
                onClick = { if (!state.working) confirmReset = false },
                modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
            )
            SettingsButton(
                stringResource(R.string.settings_reset),
                ButtonKind.Danger,
                onClick = {
                    helpAction = "reset"
                    tried = true
                    settingsViewModel.resetProduct {
                        confirmReset = false
                        gamepad.reloadFaceKeys?.invoke()
                    }
                },
                modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
            )
        }
    }
}

/** The Bluetooth restart, the extras kept off the Extras tab and the dock delays. */
@Composable
private fun AdvancedSettings(
    state: SettingsUiState,
    busy: Boolean,
    settingsViewModel: SettingsViewModel,
) {
    val dockPad = state.dockPad
    SettingsGroup {
        SettingRow(
            title = stringResource(R.string.settings_bluetooth_reconnect),
            description = stringResource(R.string.settings_restart_bluetooth_to_bring_back),
            checked = dockPad.bluetoothReconnect,
            enabled = dockPad.masterEnabled && !busy,
            onCheckedChange = settingsViewModel::setBluetoothReconnectEnabled,
            modifier = Modifier.testTag(TestIds.BLUETOOTH_RECONNECT),
        )
        dockPad.systemExtras.filter { it.advanced }.forEach { extra ->
            SettingsGroupDivider()
            val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
            SettingRow(
                title = title,
                // Extras apply only with their master switch on, which is on another tab.
                description =
                    if (dockPad.systemExtrasEnabled) {
                        description
                    } else {
                        stringResource(R.string.settings_advanced_needs_extras, description)
                    },
                checked = extra.id in dockPad.enabledSystemExtraIds,
                enabled = dockPad.masterEnabled && !busy,
                onCheckedChange = { settingsViewModel.toggleSystemExtra(extra.id, it) },
                modifier = Modifier.testTag(TestIds.extra(extra.id)),
            )
        }
        SettingsGroupDivider()
        NumberValueRow(
            title = stringResource(R.string.emulators_on_connect_ms),
            description = stringResource(R.string.emulators_delay_after_the_display_connects),
            value = dockPad.connectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = settingsViewModel::setConnectDebounceMs,
            modifier = Modifier.testTag(TestIds.CONNECT_DELAY),
            saveFailures = state.saveFailures,
            max = MirrorSettings.MAX_DEBOUNCE_MS,
        )
        SettingsGroupDivider()
        NumberValueRow(
            title = stringResource(R.string.emulators_on_disconnect_ms),
            description = stringResource(R.string.emulators_delay_after_the_display_disconnects),
            value = dockPad.disconnectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = settingsViewModel::setDisconnectDebounceMs,
            modifier = Modifier.testTag(TestIds.DISCONNECT_DELAY),
            saveFailures = state.saveFailures,
            max = MirrorSettings.MAX_DEBOUNCE_MS,
        )
    }
}

/**
 * What a Settings action reports, on whichever tab is showing: the result line, and the steps of a
 * Turn Off that did not finish. The master switch lives on the Dock tab.
 */
@Composable
internal fun SettingsFeedback(
    settingsViewModel: SettingsViewModel,
    snackbar: SnackbarHostState,
) {
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    ShowOnce(state.result, snackbar, settingsViewModel::resultShown)
    state.undoReport?.let { report ->
        val stepDone = stringResource(R.string.settings_restore_step_done)
        val stepFailed = stringResource(R.string.settings_restore_step_failed)
        val runAgain = stringResource(R.string.settings_restore_run_again)
        val context = LocalContext.current
        SettingsDialog(
            title = stringResource(R.string.settings_turn_off_did_not_finish),
            body =
                report.steps.joinToString("\n") { step ->
                    (if (step.ok) stepDone else stepFailed).format(step.name.label(context), step.detail.text(context))
                } + "\n\n$runAgain",
            onDismiss = settingsViewModel::dismissUndoReport,
            tag = TestIds.DIALOG_TURN_OFF_FAILED,
        ) {
            SettingsButton(
                stringResource(R.string.settings_done),
                ButtonKind.Plain,
                onClick = settingsViewModel::dismissUndoReport,
                modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    tag: String,
    buttons: @Composable RowScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(tag)
                    .padFaceKeys()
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
                // Reset puts its progress and failure here.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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

internal fun shareSettingsReport(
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
