package com.odininputmirror.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import java.text.DateFormat
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale

/** The saved backups, to pick one with a controller or by touch. */
@Composable
internal fun BackupList(
    names: List<String>,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    // Capped so Cancel always fits on the short landscape screen; the list scrolls instead.
    val maxHeight =
        with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * LIST_HEIGHT_FRACTION).toDp() }
    SettingsDialog(
        title = stringResource(R.string.settings_choose_backup),
        body = if (names.isEmpty()) stringResource(R.string.settings_no_backups, DOWNLOAD_FOLDER) else null,
        onDismiss = onClose,
        tag = TestIds.DIALOG_CHOOSE_BACKUP,
        content = {
            LazyColumn(Modifier.heightIn(max = maxHeight)) {
                itemsIndexed(names, key = { _, name -> name }) { index, name ->
                    ControllerMenuItem(
                        onClick = { onPick(name) },
                        modifier = Modifier.testTag(TestIds.part(TestIds.BACKUP, name)),
                        focusFirst = index == 0,
                    ) {
                        Text(
                            remember(name) { savedAt(name) ?: name },
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
    ) {
        SettingsButton(
            stringResource(R.string.settings_cancel),
            ButtonKind.Plain,
            onClick = onClose,
            modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
        )
    }
}

/** When a backup named by [downloadName] was saved, or null for a file named otherwise. */
internal fun savedAt(name: String): String? {
    val stamp = BACKUP_NAME.matchEntire(name)?.groupValues?.get(1) ?: return null
    val date = SimpleDateFormat(DOWNLOAD_STAMP, Locale.US).parse(stamp, ParsePosition(0)) ?: return null
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(date)
}

private val BACKUP_NAME = Regex("""rp6-dock-doctor-backup-(\d{8}-\d{6})\.json""")
private const val LIST_HEIGHT_FRACTION = 0.5f
