package com.odininputmirror.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors

private const val LARGEST_RAIL_TEXT = 1.05f

enum class RailTab(
    @param:StringRes val label: Int,
    val icon: ImageVector,
) {
    Dock(R.string.app_rail_dock, Icons.Outlined.Monitor),
    Gestures(R.string.app_rail_gestures, Icons.Outlined.Gesture),
    Controllers(R.string.app_rail_controllers, Icons.Outlined.SportsEsports),
    Extras(R.string.app_rail_extras, Icons.Outlined.Tune),
    Emulators(R.string.app_rail_emulators, Icons.Outlined.Cancel),
    Settings(R.string.app_rail_settings, Icons.Outlined.Settings),
    Help(R.string.app_rail_help, Icons.AutoMirrored.Outlined.HelpOutline),
}

@Composable
internal fun LeftRail(
    selected: RailTab,
    onSelect: (RailTab) -> Unit,
    tabFocus: Map<RailTab, FocusRequester>,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Focus the newly selected tab only when the selection changes (user picked a tab).
    // Do not fight text fields / IME on unrelated recompositions.
    LaunchedEffect(selected) {
        // requestFocus throws while the item is not attached; the D-pad still reaches it.
        tabFocus[selected]?.let { runCatching { it.requestFocus() } }
    }

    val hairline = MaterialTheme.colorScheme.outline
    // focusGroup: Up/Down stay on tabs; Right enters the pane. Without this, Down from a pane
    // row can jump back into the rail (shared 2D focus pool with the adjacent column).
    CompositionLocalProvider(LocalDensity provides railDensity()) {
        Column(
            modifier =
                modifier
                    .width(128.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.background)
                    .drawBehind {
                        val x = size.width - 0.5.dp.toPx()
                        drawLine(hairline, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                    // Entering the rail, from the pane or from no focus after a touch, lands on the open tab.
                    .focusProperties { onEnter = { tabFocus[selected]?.requestFocus() } }
                    .focusGroup()
                    .padding(top = 5.dp),
        ) {
            RailTitle()
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
            ) {
                RailTab.entries.forEach { tab ->
                    val active = tab == selected
                    val requester = tabFocus[tab]
                    RailItem(
                        label = stringResource(tab.label),
                        icon = tab.icon,
                        active = active,
                        role = Role.Tab,
                        modifier =
                            Modifier
                                .testTag(TestIds.rail(tab.name))
                                .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                                .semantics { this.selected = active },
                    ) {
                        onSelect(tab)
                        // Throws while the item is not attached; the D-pad still reaches it.
                        requester?.let { runCatching { it.requestFocus() } }
                    }
                }
            }
            RailItem(
                label = stringResource(R.string.app_rail_exit),
                icon = Icons.AutoMirrored.Outlined.Logout,
                active = false,
                role = Role.Button,
                onClick = onExit,
            )
        }
    }
}

/** Android's text size, as far as every tab still fits with its whole name: the rail cannot grow. */
@Composable
private fun railDensity(): Density {
    val density = LocalDensity.current
    return Density(density.density, density.fontScale.coerceAtMost(LARGEST_RAIL_TEXT))
}

@Composable
private fun RailTitle() {
    val name = stringResource(R.string.app_rail_title)
    val lead = MaterialTheme.dockColors.titleLead
    Text(
        buildAnnotatedString {
            append(name)
            addStyle(SpanStyle(color = lead), 0, name.indexOf(' '))
        },
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 9.dp, bottom = 9.dp)
                .semantics { heading() },
    )
}

@Composable
private fun RailItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    role: Role,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                // Clear of the line down the rail's edge.
                .padding(end = 1.dp)
                .border(
                    width = if (focused) 1.dp else 0.dp,
                    color = if (focused) MaterialTheme.dockColors.railFocus else Color.Transparent,
                ).background(
                    when {
                        focused -> MaterialTheme.dockColors.railFocusBg
                        active -> MaterialTheme.dockColors.railOpen
                        else -> Color.Transparent
                    },
                ).clickable(interactionSource = interaction, indication = null, role = role, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color =
            if (active || focused) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier =
                Modifier
                    .padding(start = 12.dp)
                    .size(20.dp),
        )
        Text(
            label,
            color = color,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp),
        )
    }
}

@Composable
internal fun PaneColumn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    // Must be registered per visible pane.
    RightStickScroll(LocalGamepadBridge.current, scroll)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .focusGroup()
                .verticalScroll(scroll)
                .padding(start = 24.dp, top = 15.dp, end = 24.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

/** Fixed-geometry toggle: same size on/off; color only. */
@Composable
internal fun FixedToggle(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.dockColors
    val track =
        when {
            checked && enabled -> MaterialTheme.colorScheme.primary
            checked -> colors.disabledTrackOn
            enabled -> colors.borderStrong
            else -> colors.borderStrong.copy(alpha = 0.4f)
        }
    val thumb =
        when {
            checked && enabled -> MaterialTheme.colorScheme.onPrimary
            checked -> colors.disabledThumbOn
            enabled -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        }
    Box(
        modifier =
            Modifier
                .size(width = 34.dp, height = 20.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(track)
                // Decorative only: the SettingRow owns focus so D-pad Down walks rows, not the thumb.
                .focusProperties { canFocus = false }
                .clearAndSetSemantics {}
                .clickable(
                    enabled = enabled,
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {
                    onCheckedChange(!checked)
                }.padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier =
                Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(thumb),
        )
    }
}
