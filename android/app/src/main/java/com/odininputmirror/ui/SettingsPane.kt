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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
        SectionHeader("Controls", "Mapping and built-in controller detection.")
        ActionRow(
            title = "Map Controls",
            description =
                if (canMap) {
                    "Change button mapping for the assigned controller."
                } else {
                    "Please assign a controller first using the Controllers tab."
                },
        ) {
            RowAction("Set Up", onClick = onOpenMapping, enabled = canMap, accent = true)
        }
        ActionRow(
            title = "Built-In Controller",
            description =
                if (mirror.autoMirrorEnabled) {
                    "Turn off automatic forwarding on the dock tab first."
                } else {
                    "Choose this handheld's default controller if the wrong one was detected."
                },
        ) {
            RowAction("Choose", onClick = onOpenBuiltInPicker, enabled = canPickBuiltIn)
        }

        SectionHeader("Rumble", "Vibration while the assigned controller is forwarded.")
        SettingRow(
            title = "Forward Rumble",
            description = "Send vibration to the external controller while forwarding.",
            checked = dockPad.rumbleEnabled,
            enabled = dockPad.masterEnabled,
            onCheckedChange = settingsViewModel::setRumbleEnabled,
        )
        NumberValueRow(
            title = "Strength (%)",
            description = "How hard the pulse is.",
            value = dockPad.rumbleStrength.toLong(),
            disabled = !dockPad.masterEnabled,
            onChange = { settingsViewModel.setRumbleStrength(it.toInt().coerceIn(0, 100)) },
            maxDigits = 3,
            maxValue = 100L,
        )
        ActionRow(
            title = "Test Rumble",
            description =
                if (canTestRumble) {
                    "Send a short pulse to the source controller."
                } else if (!rumblePrefOn) {
                    "Turn on forward rumble first."
                } else if (!mirror.enabled) {
                    "Works while forwarding is running."
                } else {
                    "Turn on RP6 Dock Doctor first."
                },
        ) {
            RowAction("Test", onClick = { settingsViewModel.testRumble() }, enabled = canTestRumble, accent = true)
        }

        SectionHeader("Notifications", "Keeps the supervisor alive in the background.")
        SettingRow(
            title = "Status Notification",
            description = "Allow the status notification, or change it in system settings.",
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
                        settingsViewModel.noteFailure(
                            "Could not open notification settings. Open the system settings app and allow notifications for RP6 Dock Doctor.",
                        )
                    }
                }
            },
        )

        SectionHeader("Help", "Export logs if something breaks.")
        ActionRow(
            title = "Share Diagnostics",
            description = "Package a report to attach when you ask for help.",
        ) {
            RowAction(
                "Share",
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
                title = "Save Diagnostics",
                description = "Save the report under downloads.",
            ) {
                RowAction(
                    "Save",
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
            title = "Clear Logs",
            description = "Empty the log before reproducing a bug.",
        ) {
            RowAction(
                "Clear",
                onClick = {
                    helpAction = "clear"
                    settingsViewModel.clearLogs()
                },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "clear",
            )
        }

        SectionHeader("Maintenance", "Undo system changes, or return to first-run defaults.")
        ActionRow(
            title = "Restore Stock",
            description = "Turn off and undo every system change. Do this before uninstalling.",
        ) {
            RowAction(
                "Restore",
                onClick = { confirmRestore = true },
                enabled = !state.working,
                loading = state.working && helpAction == "restore",
            )
        }
        ActionRow(
            title = "Reset RP6 Dock Doctor",
            description =
                "Restore stock, then clear settings, controller slots, mappings, and the Bluetooth pad list. " +
                    "Forwarding stays off.",
        ) {
            RowAction(
                "Reset",
                onClick = { confirmReset = true },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "reset",
            )
        }
    }

    if (confirmRestore) {
        SettingsDialog(
            title = "Restore stock?",
            body =
                "This turns RP6 Dock Doctor off, stops forwarding, brings back hidden controllers, " +
                    "and writes back dock extras. Your settings stay. Turn it back on from the dock tab.",
            onDismiss = { if (!state.working) confirmRestore = false },
        ) {
            SettingsButton("Cancel", MaterialTheme.colorScheme.surface, onClick = { confirmRestore = false })
            SettingsButton(
                "Restore",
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
        SettingsDialog(
            title = if (report.ok) "Stock restored" else "Restore stock did not finish",
            body =
                report.steps.joinToString("\n") { step ->
                    "${if (step.ok) "Done" else "Failed"} · ${step.name}: ${step.detail}"
                } + if (report.ok) "" else "\n\nRun it again, or see Recovery in Help for manual steps.",
            onDismiss = settingsViewModel::dismissRestoreReport,
        ) {
            SettingsButton("Done", MaterialTheme.colorScheme.surface, onClick = settingsViewModel::dismissRestoreReport)
        }
    }

    if (confirmReset) {
        SettingsDialog(
            title = "Reset RP6 Dock Doctor?",
            body =
                "This restores stock, then restores defaults and clears controller slots and mappings. " +
                    "Forwarding stays off until you turn on Enable RP6 Dock Doctor in Dock.",
            onDismiss = { if (!state.working) confirmReset = false },
        ) {
            SettingsButton("Cancel", MaterialTheme.colorScheme.surface, onClick = { confirmReset = false })
            SettingsButton(
                "Reset",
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
            putExtra(Intent.EXTRA_SUBJECT, "RP6 Dock Doctor diagnostics")
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    return runCatching { context.startActivity(Intent.createChooser(send, "Share Diagnostics")) }
        .onFailure { AppLog.w(SETTINGS_PANE_TAG, "Could not open the share sheet", it) }
        .isSuccess
}

private const val SETTINGS_PANE_TAG = "SettingsPane"
