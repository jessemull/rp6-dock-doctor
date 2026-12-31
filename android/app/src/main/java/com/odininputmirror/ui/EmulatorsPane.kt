package com.odininputmirror.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.odininputmirror.R
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.pack.AutoCloseApp
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EmulatorsPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onAddApp: (String) -> Unit,
    onToggleApp: (String, Boolean) -> Unit,
    onRemoveApp: (String) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var turningOff by rememberSaveable { mutableStateOf<String?>(null) }
    val enabled = dockPad.masterEnabled && !busy
    val labels = dockPad.installedApps.associate { it.packageName to it.label }
    val available = dockPad.installedApps.filter { it.packageName !in dockPad.autoCloseAppNames }
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_emulators),
            stringResource(R.string.emulators_restart_chosen_emulators_when_you),
        )
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.emulators_add_app),
                description = stringResource(R.string.emulators_add_app_description),
            ) {
                RowAction(
                    stringResource(R.string.emulators_add),
                    onClick = { picking = true },
                    enabled = enabled && available.isNotEmpty(),
                    modifier = Modifier.testTag(TestIds.AUTO_CLOSE_ADD),
                )
            }
            dockPad.autoCloseAppNames.sortedBy { (labels[it] ?: it).lowercase() }.forEach { pkg ->
                SettingsGroupDivider()
                AppRow(
                    packageName = pkg,
                    name = labels[pkg] ?: pkg,
                    checked = pkg in dockPad.hookPackageNames,
                    enabled = enabled,
                    onCheckedChange = { on -> if (on) onToggleApp(pkg, true) else turningOff = pkg },
                )
            }
        }
    }
    turningOff?.let { pkg ->
        TurnOffAppDialog(
            name = labels[pkg] ?: pkg,
            onKeepOff = {
                onToggleApp(pkg, false)
                turningOff = null
            },
            onRemove = {
                onRemoveApp(pkg)
                turningOff = null
            },
            onClose = { turningOff = null },
        )
    }
    if (picking) {
        AppPicker(
            available = available,
            added = dockPad.autoCloseAppNames.toSet(),
            onAdd = onAddApp,
            onUndo = onRemoveApp,
            onClose = { picking = false },
        )
    }
}

/** The row owns focus and the click, as in [SettingRow], so D-pad Down walks the apps. */
@Composable
private fun AppRow(
    packageName: String,
    name: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    val toggleState = stringResource(if (checked) R.string.toggle_on else R.string.toggle_off)
    Row(
        modifier =
            Modifier
                .testTag(TestIds.autoCloseApp(packageName))
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else Color.Transparent,
                    shape = shape,
                ).semantics {
                    toggleableState = ToggleableState(checked)
                    stateDescription = toggleState
                    if (!enabled) disabled()
                }.clickable(interactionSource = interaction, indication = null, role = Role.Switch) {
                    if (enabled) onCheckedChange(!checked)
                }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(packageName, size = 24.dp)
        AppName(name, Modifier.weight(1f))
        FixedToggle(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AppPicker(
    available: List<AutoCloseApp>,
    added: Set<String>,
    onAdd: (String) -> Unit,
    onUndo: (String) -> Unit,
    onClose: () -> Unit,
) {
    // The list is fixed while the picker is open: an added app stays put, offering Undo, so the rows
    // never shift under the controller's focus.
    val apps = remember { available }
    // Capped so Cancel always fits on the short landscape screen; the list scrolls instead.
    val maxHeight =
        with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * PICKER_HEIGHT_FRACTION).toDp() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.DIALOG_ADD_APP)
                    .padFaceKeys()
                    .fillMaxWidth(PICKER_WIDTH_FRACTION)
                    .widthIn(max = 640.dp)
                    .heightIn(max = maxHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                stringResource(R.string.emulators_add_an_app),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.emulators_picker_message),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(12.dp))
            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                apps.forEach { app ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIcon(app.packageName, size = 28.dp)
                        AppName(app.label, Modifier.weight(1f))
                        val isAdded = app.packageName in added
                        // Every row has the same button, so a screen reader is told which app it is for.
                        val spoken =
                            stringResource(
                                if (isAdded) R.string.emulators_undo_named else R.string.emulators_add_named,
                                app.label,
                            )
                        RowAction(
                            stringResource(if (isAdded) R.string.emulators_undo else R.string.emulators_add),
                            onClick = { if (isAdded) onUndo(app.packageName) else onAdd(app.packageName) },
                            modifier =
                                Modifier
                                    .testTag(TestIds.autoClosePick(app.packageName))
                                    .semantics { contentDescription = spoken },
                            danger = isAdded,
                            compact = true,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                SettingsButton(
                    stringResource(R.string.settings_done),
                    ButtonKind.Primary,
                    onClick = onClose,
                    modifier = Modifier.testTag(TestIds.PICKER_DONE),
                )
            }
        }
    }
}

@Composable
private fun AppIcon(
    packageName: String,
    size: Dp = 40.dp,
) {
    val packageManager = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value =
            withContext(Dispatchers.IO) {
                runCatching {
                    packageManager.getApplicationIcon(packageName).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
                    // Neither the package nor the message, which holds it: a shared report must not name apps.
                }.onFailure { AppLog.i("EmulatorsPane", "No icon for a listed app: ${it.javaClass.simpleName}") }
                    .getOrNull()
            }
    }
    val loaded = icon
    if (loaded != null) {
        Image(loaded, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

@Composable
private fun AppName(
    name: String,
    modifier: Modifier,
) {
    Text(
        name,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 18.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TurnOffAppDialog(
    name: String,
    onKeepOff: () -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.DIALOG_TURN_OFF_APP)
                    .padFaceKeys()
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                stringResource(R.string.emulators_turn_off_title, name),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.emulators_turn_off_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SettingsButton(
                    stringResource(R.string.emulators_keep_it_off),
                    ButtonKind.Plain,
                    onKeepOff,
                    Modifier.testTag(TestIds.DIALOG_KEEP_OFF),
                )
                SettingsButton(
                    stringResource(R.string.emulators_remove),
                    ButtonKind.Danger,
                    onRemove,
                    Modifier.testTag(TestIds.DIALOG_CONFIRM),
                )
            }
        }
    }
}

private const val ICON_PX = 96
private const val PICKER_HEIGHT_FRACTION = 0.9f
private const val PICKER_WIDTH_FRACTION = 0.7f
