package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PrivilegedServiceStatus

@Composable
internal fun WelcomeStep(serviceStatus: PrivilegedServiceStatus?) {
    SettingsGroup {
        DeviceStatusRow(serviceStatus)
        SettingsGroupDivider()
        StepRow(
            number = 1,
            title = stringResource(R.string.dock_dock_options),
            description = stringResource(R.string.setup_wizard_covers_options),
        )
        SettingsGroupDivider()
        StepRow(
            number = 2,
            title = stringResource(R.string.app_rail_gestures),
            description = stringResource(R.string.setup_wizard_covers_gestures),
        )
        SettingsGroupDivider()
        StepRow(
            number = 3,
            title = stringResource(R.string.app_rail_controllers),
            description = stringResource(R.string.setup_wizard_covers_controllers),
        )
    }
}

/** Names this control for the D-pad, and where Up and Down go from it; null leaves a direction to the default. */
private fun Modifier.focusLink(
    self: FocusRequester,
    up: FocusRequester? = null,
    down: FocusRequester? = null,
): Modifier =
    focusProperties {
        up?.let { this.up = it }
        down?.let { this.down = it }
    }.focusRequester(self)

@Composable
internal fun OptionsStep(
    notifState: AppNotificationState?,
    onNotifications: () -> Unit,
    dockController: DockController,
    busy: Boolean,
    onDockController: (DockController) -> Unit,
    lastRowFocus: FocusRequester,
    belowFocus: FocusRequester,
) {
    val context = LocalContext.current
    var tileAnswer by remember { mutableStateOf<Boolean?>(null) }
    // The D-pad picks its next control by screen distance, which skips a full-width row that sits
    // between two right-aligned buttons. These rows are few and in a fixed order, so walk them in it.
    val notificationFocus = remember { FocusRequester() }
    val toggleOwnFocus = remember { FocusRequester() }
    val toggleFocus = if (canAskToAddTile) toggleOwnFocus else lastRowFocus
    val tileFocus = lastRowFocus
    val (stateLabel, tone) =
        when (notifState) {
            null -> stringResource(R.string.setup_wizard_checking) to StatusTone.Busy
            AppNotificationState.Allowed -> stringResource(R.string.setup_wizard_allowed) to StatusTone.Good
            AppNotificationState.NotGranted -> stringResource(R.string.setup_wizard_not_allowed) to StatusTone.Wait
            AppNotificationState.TurnedOff -> stringResource(R.string.setup_wizard_turned_off) to StatusTone.Wait
        }
    SettingsGroup {
        ActionRow(
            title = stringResource(R.string.settings_status_notification),
            description = stringResource(R.string.settings_allow_the_status_notification_or),
        ) {
            StatusDot(tone, 8.dp)
            Text(
                stateLabel.removeSuffix("…"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp,
                modifier = Modifier.padding(end = 8.dp).testTag(TestIds.WIZARD_NOTIFICATIONS_STATE + notifState),
            )
            RowAction(
                stringResource(
                    if (notifState == AppNotificationState.Allowed) {
                        R.string.setup_wizard_turn_off
                    } else {
                        R.string.setup_wizard_turn_on
                    },
                ),
                onClick = onNotifications,
                modifier =
                    Modifier
                        .focusLink(notificationFocus, down = toggleFocus)
                        .testTag(TestIds.WIZARD_NOTIFICATIONS),
            )
        }
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.dock_use_retroid_controls_when_docked),
            description = stringResource(R.string.dock_use_retroid_controls_when_docked_description),
            checked = dockController == DockController.BuiltIn,
            enabled = !busy,
            onCheckedChange = { useRetroid ->
                onDockController(if (useRetroid) DockController.BuiltIn else DockController.External)
            },
            modifier =
                Modifier
                    .focusLink(
                        toggleFocus,
                        up = notificationFocus,
                        down = if (canAskToAddTile) tileFocus else belowFocus,
                    ).testTag(TestIds.RETROID_CONTROLS),
        )
        if (canAskToAddTile) {
            SettingsGroupDivider()
            ActionRow(
                title = stringResource(R.string.dock_quick_settings_tile),
                description =
                    tileAnswer?.let { added ->
                        stringResource(if (added) R.string.dock_tile_added else R.string.dock_tile_not_added)
                    } ?: stringResource(R.string.dock_quick_settings_tile_description),
            ) {
                RowAction(
                    stringResource(R.string.dock_add_tile),
                    onClick = { askToAddTile(context) { tileAnswer = it } },
                    modifier =
                        Modifier
                            .focusLink(tileFocus, up = toggleFocus, down = belowFocus)
                            .testTag(TestIds.ADD_TILE),
                )
            }
        }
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
    WizardListRow(
        leading = { StatusDot(tone, 10.dp) },
        title = title,
        description = body,
        modifier = Modifier.testTag(TestIds.WIZARD_DEVICE + status),
    )
}

/**
 * A row whose marker lines up with the title, like the Dock status headline, with the description
 * starting under the title rather than under the marker.
 */
@Composable
private fun WizardListRow(
    leading: @Composable () -> Unit,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.width(WizardMarker), contentAlignment = Alignment.Center) { leading() }
            Spacer(Modifier.width(WizardMarkerGap))
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
        }
        Spacer(Modifier.height(RowTextGap))
        Text(
            description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = WizardMarker + WizardMarkerGap),
        )
    }
}

/** A numbered step: the number sits centered on the title and description together. */
@Composable
private fun StepRow(
    number: Int,
    title: String,
    description: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepNumber(number)
        Spacer(Modifier.width(WizardMarkerGap))
        Column {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(RowTextGap))
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun StepNumber(number: Int) {
    Box(
        modifier =
            Modifier
                .size(WizardMarker)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            style =
                TextStyle(
                    lineHeight = 15.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
        )
    }
}

private val WizardMarker = 28.dp
private val WizardMarkerGap = 10.dp
