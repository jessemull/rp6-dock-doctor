package com.odininputmirror.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors

enum class RailTab(
    @param:StringRes val label: Int,
    val icon: ImageVector,
) {
    Dock(R.string.app_rail_dock, Icons.Outlined.Monitor),
    Gestures(R.string.app_rail_gestures, Icons.Outlined.Gesture),
    Controllers(R.string.app_rail_controllers, Icons.Outlined.SportsEsports),
    Extras(R.string.app_rail_extras, Icons.Outlined.Tune),
    Emulators(R.string.app_rail_emulators, Icons.Outlined.VideogameAsset),
    Settings(R.string.app_rail_settings, Icons.Outlined.Settings),
    Help(R.string.app_rail_help, Icons.AutoMirrored.Outlined.HelpOutline),
}

@Composable
internal fun LeftRail(
    selected: RailTab,
    onSelect: (RailTab) -> Unit,
    tabFocus: Map<RailTab, FocusRequester>,
    modifier: Modifier = Modifier,
) {
    // Focus the newly selected tab only when the selection changes (user picked a tab).
    // Do not fight text fields / IME on unrelated recompositions.
    LaunchedEffect(selected) {
        tabFocus[selected]?.let { runCatching { it.requestFocus() } }
    }

    // focusGroup: Up/Down stay on tabs; Right enters the pane. Without this, Down from a pane
    // row can jump back into the rail (shared 2D focus pool with the adjacent column).
    Column(
        modifier =
            modifier
                .width(136.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .focusGroup()
                .padding(vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.app_rail_rp6_dock_ndoctor),
                color = MaterialTheme.colorScheme.onSurface,
                style =
                    TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.2).sp,
                        lineHeight = 17.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle =
                            LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                    ),
            )
            Image(
                painter = painterResource(R.drawable.ic_launcher_mark),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 14.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline),
        )
        Spacer(Modifier.height(4.dp))

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
        ) {
            RailTab.entries.forEach { tab ->
                val active = tab == selected
                val interaction = remember(tab) { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                val shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
                val requester = tabFocus[tab]
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(end = 8.dp)
                            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                            .clip(shape)
                            .border(
                                width = if (focused) 2.dp else 0.dp,
                                color =
                                    if (focused) {
                                        MaterialTheme.dockColors.focus
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                shape = shape,
                            ).background(
                                when {
                                    active -> MaterialTheme.colorScheme.primaryContainer
                                    focused -> MaterialTheme.dockColors.focusBg
                                    else -> MaterialTheme.colorScheme.surface
                                },
                            ).semantics { this.selected = active }
                            .clickable(interactionSource = interaction, indication = null, role = Role.Tab) {
                                onSelect(tab)
                                requester?.let { runCatching { it.requestFocus() } }
                            },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Selected swatch: full row height (not a mid-row stub).
                    Box(
                        modifier =
                            Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .background(
                                    if (active) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                ),
                    )
                    val tabColor =
                        when {
                            active -> MaterialTheme.colorScheme.primary
                            focused -> MaterialTheme.dockColors.focus
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        tint = tabColor,
                        modifier =
                            Modifier
                                .padding(start = 8.dp)
                                .size(20.dp),
                    )
                    Text(
                        stringResource(tab.label),
                        color = tabColor,
                        fontSize = 15.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp, top = 11.dp, bottom = 11.dp),
                    )
                }
            }
        }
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
internal fun QuietStatus(text: String) {
    Text(text, color = MaterialTheme.dockColors.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

/** Fixed-geometry toggle: same size on/off; color only. */
@Composable
internal fun FixedToggle(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val track = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.dockColors.borderStrong
    val thumb = if (checked) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier =
            Modifier
                .size(width = 40.dp, height = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (enabled) track else track.copy(alpha = 0.4f))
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
                    .size(18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (enabled) thumb else thumb.copy(alpha = 0.5f)),
        )
    }
}
