package com.odininputmirror.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

/** Saving the settings to a file, and putting one back. */
@Composable
internal fun BackupSettings(
    state: SettingsUiState,
    settingsViewModel: SettingsViewModel,
) {
    // The button that started the work, for its spinner; other rows of Settings work too.
    var pressed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.working) {
        if (!state.working) pressed = null
    }
    DisposableEffect(settingsViewModel) { onDispose(settingsViewModel.backup::left) }
    SettingsGroup {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ActionRow(
                title = stringResource(R.string.settings_save_backup),
                description = stringResource(R.string.settings_save_backup_description),
            ) {
                RowAction(
                    stringResource(R.string.settings_save),
                    onClick = {
                        pressed = TestIds.SAVE_BACKUP
                        settingsViewModel.backup.save()
                    },
                    enabled = !state.working,
                    loading = state.working && pressed == TestIds.SAVE_BACKUP,
                    modifier = Modifier.testTag(TestIds.SAVE_BACKUP),
                )
            }
            SettingsGroupDivider()
        }
        ActionRow(
            title = stringResource(R.string.settings_restore_backup),
            description = stringResource(R.string.settings_restore_backup_description),
        ) {
            RowAction(
                stringResource(R.string.settings_restore),
                onClick = {
                    pressed = TestIds.RESTORE_BACKUP
                    settingsViewModel.backup.choose()
                },
                enabled = !state.working,
                loading = state.working && pressed == TestIds.RESTORE_BACKUP,
                modifier = Modifier.testTag(TestIds.RESTORE_BACKUP),
            )
        }
    }
    state.backups?.let { names ->
        BackupList(
            names = names,
            onPick = { name ->
                pressed = TestIds.RESTORE_BACKUP
                settingsViewModel.backup.open(name)
            },
            onClose = settingsViewModel.backup::closeList,
        )
    }
    state.backupToRestore?.let { backup ->
        SettingsDialog(
            title = stringResource(R.string.settings_restore_backup_confirm_title),
            body = stringResource(R.string.settings_restore_backup_confirm_body),
            onDismiss = settingsViewModel.backup::dismiss,
            tag = TestIds.DIALOG_RESTORE_BACKUP,
        ) {
            SettingsButton(
                stringResource(R.string.settings_cancel),
                ButtonKind.Plain,
                onClick = settingsViewModel.backup::dismiss,
                modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
            )
            SettingsButton(
                stringResource(R.string.settings_restore),
                ButtonKind.Danger,
                onClick = {
                    pressed = TestIds.RESTORE_BACKUP
                    settingsViewModel.backup.restore(backup)
                },
                modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
            )
        }
    }
}
