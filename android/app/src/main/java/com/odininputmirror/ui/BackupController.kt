package com.odininputmirror.ui

import android.content.Context
import androidx.annotation.StringRes
import com.odininputmirror.R
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.BackupException
import com.odininputmirror.data.DOWNLOAD_FOLDER
import com.odininputmirror.data.SettingsBackup
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Saving the settings to a file and reading them back. Each throws [BackupException] with the reason. */
class BackupActions(
    val export: () -> String,
    val check: (String) -> SettingsBackup.Checked,
    val restore: (SettingsBackup.Checked) -> Unit,
    /** The names of the saved backups, newest first. */
    val list: () -> List<String>,
    /** The text of one of them. */
    val read: (String) -> String,
)

/** Save Backup and Restore Backup, for [SettingsViewModel]. */
class BackupController internal constructor(
    private val appContext: Context,
    private val actions: BackupActions,
    /** Shows these backups to pick from, and closes the list with null. */
    private val listed: (List<String>?) -> Unit,
    /** Holds a good backup while the user is asked, and lets it go with null. */
    private val waiting: (SettingsBackup.Checked?) -> Unit,
    /** Runs one settings action in the background and shows what it returns, or the failure text. */
    private val run: (String, suspend () -> String?) -> Unit,
    /** Keeps other changes of the settings out while they are replaced, and acts on them afterwards. */
    private val restoring: suspend (() -> Unit) -> Unit,
) {
    private val _restored = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits after each backup put in place. */
    val restored: SharedFlow<Unit> = _restored.asSharedFlow()

    /** Save the settings in Downloads/Rp6DockDoctor, which an uninstall leaves alone. */
    fun save() =
        run(appContext.getString(R.string.settings_result_could_not_save_backup)) {
            val name = downloadName("backup", "json")
            writeDownload(appContext, name, "application/json") { explained(actions.export) }
            AppLog.i(TAG, "Backup saved to Downloads/$DOWNLOAD_FOLDER")
            appContext.getString(R.string.settings_result_saved_to_downloads, DOWNLOAD_FOLDER, name)
        }

    // Whether the user is still there to pick from the backups being looked for.
    @Volatile
    private var looking = false

    /** Look for backups and show them to pick from. */
    fun choose() {
        looking = true
        run(appContext.getString(R.string.settings_result_could_not_list_backups)) {
            val names = actions.list()
            if (looking) listed(names)
            null
        }
    }

    /** The user left Settings: a list still being read would open by itself when they return. */
    fun left() {
        looking = false
    }

    fun closeList() = listed(null)

    /** Read the backup the user picked. A good one waits for their answer. */
    fun open(name: String) {
        closeList()
        run(appContext.getString(R.string.settings_result_could_not_restore_backup)) {
            waiting(explained { actions.check(actions.read(name)) })
            null
        }
    }

    fun dismiss() = waiting(null)

    fun restore(backup: SettingsBackup.Checked) {
        dismiss()
        run(appContext.getString(R.string.settings_result_could_not_restore_backup)) {
            restoring { explained { actions.restore(backup) } }
            _restored.tryEmit(Unit)
            appContext.getString(
                if (backup.leftOut) {
                    R.string.settings_result_backup_restored_in_part
                } else {
                    R.string.settings_result_backup_restored
                },
            )
        }
    }

    /** [action], with a refusal in the user's words. */
    private fun <T> explained(action: () -> T): T =
        runCatching(action).getOrElse { error ->
            throw if (error is BackupException) {
                AppLog.w(TAG, "Backup refused: ${error.reason}")
                UserFacingException(appContext.getString(error.reason.text()))
            } else {
                error
            }
        }

    private companion object {
        const val TAG = "SettingsBackup"
    }
}

@StringRes
private fun BackupException.Reason.text(): Int =
    when (this) {
        BackupException.Reason.NotABackup -> R.string.backup_not_a_backup
        BackupException.Reason.TooLarge -> R.string.backup_too_large
        BackupException.Reason.FromNewerVersion -> R.string.backup_from_newer_version
        BackupException.Reason.Damaged -> R.string.backup_damaged
        BackupException.Reason.NotSaved -> R.string.backup_not_saved
    }
