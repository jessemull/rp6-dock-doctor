package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors

@Composable
internal fun SectionHeader(
    title: String,
    description: String? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (description != null) {
            Spacer(Modifier.height(2.dp))
            // Default Compose lineHeight is ~1.5× and looks like two unrelated lines when copy wraps.
            Text(
                description,
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
    }
}

/** Compact health tone for Dock status rows (dot + label; never color alone). */
internal enum class StatusTone { Good, Busy, Wait, Off, Bad }

internal data class StatusItem(
    val title: String,
    val label: String,
    val tone: StatusTone,
)

@Composable
internal fun DockStatusCard(
    items: List<StatusItem>,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val titleStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    // Title column = widest title so badges share one start edge without a fixed guess.
    val titleColWidth =
        remember(items, textMeasurer, density) {
            if (items.isEmpty()) {
                0.dp
            } else {
                with(density) {
                    // Slack covers measurer undershoot + italic/descender ink overhang (Display's y).
                    items
                        .maxOf { item ->
                            textMeasurer.measure(text = item.title, style = titleStyle).size.width
                        }.toDp() + 10.dp
                }
            }
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    item.title,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(titleColWidth),
                )
                StatusBadge(item.label, item.tone)
            }
        }
    }
}

@Composable
internal fun statusToneColor(tone: StatusTone): Color =
    when (tone) {
        StatusTone.Good -> MaterialTheme.dockColors.statusGood
        StatusTone.Busy -> MaterialTheme.dockColors.statusBusy
        StatusTone.Wait -> MaterialTheme.dockColors.statusWait
        StatusTone.Bad -> MaterialTheme.dockColors.statusBad
        StatusTone.Off -> MaterialTheme.dockColors.statusOff
    }

@Composable
internal fun StatusBadge(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val (toneColor, toneSoft) =
        when (tone) {
            StatusTone.Good -> MaterialTheme.dockColors.statusGood to MaterialTheme.dockColors.statusGoodSoft
            StatusTone.Busy -> MaterialTheme.dockColors.statusBusy to MaterialTheme.dockColors.statusBusySoft
            StatusTone.Wait -> MaterialTheme.dockColors.statusWait to MaterialTheme.dockColors.statusWaitSoft
            StatusTone.Bad -> MaterialTheme.dockColors.statusBad to MaterialTheme.dockColors.statusBadSoft
            StatusTone.Off -> MaterialTheme.dockColors.statusOff to MaterialTheme.dockColors.statusOffSoft
        }
    Text(
        label,
        color = toneColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 11.sp,
        maxLines = 1,
        softWrap = false,
        overflow = overflow,
        modifier =
            modifier
                .clip(RoundedCornerShape(999.dp))
                .background(toneSoft.copy(alpha = 0.55f))
                .border(1.dp, toneColor.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun SettingRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    val toggleState = stringResource(if (checked) R.string.toggle_on else R.string.toggle_off)
    // Always focusable so D-pad can walk greyed rows (e.g. Extras children when master is off).
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surface)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).semantics {
                    toggleableState = ToggleableState(checked)
                    stateDescription = toggleState
                    if (!enabled) disabled()
                }.clickable(interactionSource = interaction, indication = null, role = Role.Switch) {
                    if (enabled) onCheckedChange(!checked)
                }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.dockColors.textMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.dockColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
        FixedToggle(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/** Same card chrome as [SettingRow], but trailing actions instead of a toggle. */
@Composable
internal fun ActionRow(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 15.sp)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = trailing,
        )
    }
}

/** Compact trailing control for [ActionRow] (matches toggle-card density). */
@Composable
internal fun RowAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
    accent: Boolean = false,
    loading: Boolean = false,
    // Non-null makes this one option of a choice: selected options are drawn as accent.
    selected: Boolean? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    val canClick = enabled && !loading
    val accented = accent || selected == true
    val bg =
        when {
            !canClick && !loading -> MaterialTheme.colorScheme.surfaceVariant
            danger -> MaterialTheme.colorScheme.errorContainer
            accented -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
    val action =
        if (selected != null) {
            Modifier.selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = canClick,
                role = Role.RadioButton,
                onClick = onClick,
            )
        } else {
            Modifier.clickable(
                interactionSource = interaction,
                indication = null,
                enabled = canClick,
                onClick = onClick,
            )
        }
    Box(
        modifier =
            Modifier
                .widthIn(min = 72.dp)
                .heightIn(min = 40.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).then(action)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Keep label in composition (invisible) so width stays stable while the spinner shows.
        Text(
            label,
            color =
                when {
                    loading -> Color.Transparent
                    !enabled -> MaterialTheme.dockColors.textMuted
                    danger -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
            )
        }
    }
}

@Composable
internal fun SettingsButton(
    text: String,
    background: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else background)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).clickable(interactionSource = interaction, indication = null) { onClick() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
