package com.odininputmirror.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.data.AppLog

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
    val noPicker = stringResource(R.string.settings_could_not_open_file_picker)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
            if (file != null) settingsViewModel.backup.open(file)
        }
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
                    // Any type: a file copied from a PC often loses its own.
                    runCatching { picker.launch(arrayOf("*/*")) }
                        .onFailure {
                            AppLog.w("BackupSettings", "Could not open the file picker", it)
                            settingsViewModel.noteResult(noPicker, isError = true)
                        }
                },
                enabled = !state.working,
                loading = state.working && pressed == TestIds.RESTORE_BACKUP,
                modifier = Modifier.testTag(TestIds.RESTORE_BACKUP),
            )
        }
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
