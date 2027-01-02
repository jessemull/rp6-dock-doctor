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
import com.odininputmirror.data.DOWNLOAD_FOLDER
import com.odininputmirror.data.backupSavedAt
import java.text.DateFormat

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
    val labels = remember(names) { backupLabels(names) }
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
                            labels.getValue(name),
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

/**
 * What to call each backup: when it was saved, to the minute, or its name if the app did not name it.
 * Seconds are added to those saved in the same minute.
 */
internal fun backupLabels(names: List<String>): Map<String, String> {
    fun label(
        name: String,
        timeStyle: Int,
    ) = backupSavedAt(name)?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, timeStyle).format(it) } ?: name

    val alike = names.groupingBy { label(it, DateFormat.SHORT) }.eachCount()
    return names.associateWith { name ->
        val short = label(name, DateFormat.SHORT)
        if (alike.getValue(short) > 1) label(name, DateFormat.MEDIUM) else short
    }
}

private const val LIST_HEIGHT_FRACTION = 0.5f
