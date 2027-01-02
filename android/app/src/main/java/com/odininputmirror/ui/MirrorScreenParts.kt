package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.theme.Inter
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.launch

@Composable
internal fun SectionHeader(
    title: String,
    description: String? = null,
    // True for every section after the first, so a new section sits apart from the panel above it.
    spaced: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = if (spaced) 10.dp else 0.dp)) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.2).sp,
            lineHeight = 22.sp,
        )
        if (description != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

/** Compact health tone for Dock status rows (dot + label; never color alone). */
internal enum class StatusTone { Good, Busy, Wait, Off, Bad }

@Composable
internal fun statusToneColor(tone: StatusTone): Color =
    when (tone) {
        StatusTone.Good -> MaterialTheme.dockColors.statusGood
        StatusTone.Busy -> MaterialTheme.dockColors.statusBusy
        StatusTone.Wait -> MaterialTheme.dockColors.statusWait
        StatusTone.Bad -> MaterialTheme.dockColors.statusBad
        StatusTone.Off -> MaterialTheme.dockColors.statusOff
    }

// Between a row's title and its description.
internal val RowTextGap = 1.dp

internal val LocalInSettingsGroup = staticCompositionLocalOf { false }

/** One bordered panel of related rows. Separate rows with [SettingsGroupDivider]. */

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    val outline = MaterialTheme.colorScheme.outline
    CompositionLocalProvider(LocalInSettingsGroup provides true) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)
                    // Drawn behind the rows so a focused row's ring is not covered at the panel edge.
                    .drawBehind {
                        val stroke = 1.dp.toPx()
                        drawRoundRect(
                            color = outline,
                            topLeft = Offset(stroke / 2, stroke / 2),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = CornerRadius(6.dp.toPx() - stroke / 2),
                            style = Stroke(stroke),
                        )
                    },
            content = content,
        )
    }
}

@Composable
internal fun SettingsGroupDivider() {
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline),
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
    val grouped = LocalInSettingsGroup.current
    val shape = RoundedCornerShape(6.dp)
    val idleBackground = if (grouped) Color.Transparent else MaterialTheme.colorScheme.surface
    val idleBorder = if (grouped) Color.Transparent else MaterialTheme.colorScheme.outline
    val toggleState = stringResource(if (checked) R.string.toggle_on else R.string.toggle_off)
    // Always focusable so D-pad can walk greyed rows (e.g. Extras children when master is off).
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = if (grouped) 48.dp else 74.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else idleBackground)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else idleBorder,
                    shape = shape,
                ).semantics {
                    toggleableState = ToggleableState(checked)
                    stateDescription = toggleState
                    if (!enabled) disabled()
                }.clickable(interactionSource = interaction, indication = null, role = Role.Switch) {
                    if (enabled) onCheckedChange(!checked)
                }.padding(horizontal = 16.dp, vertical = if (grouped) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.dockColors.textMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(RowTextGap))
            Text(
                description,
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
                lineHeight = 16.sp,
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
    enabled: Boolean = true,
    trailing: @Composable RowScope.() -> Unit,
) {
    val grouped = LocalInSettingsGroup.current
    val shape = RoundedCornerShape(6.dp)
    val chrome =
        if (grouped) {
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp)
        } else {
            Modifier
                .heightIn(min = 74.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        }
    // Focus alone scrolls only as far as the button, which cuts off the text of a row at the edge.
    val wholeRow = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .bringIntoViewRequester(wholeRow)
                .onFocusChanged { if (it.hasFocus) scope.launch { wholeRow.bringIntoView() } }
                .then(chrome),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.dockColors.textMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(RowTextGap))
            Text(
                description,
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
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
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    loading: Boolean = false,
    // Non-null makes this one option of a choice: selected options get a strong outline.
    selected: Boolean? = null,
    // Shorter and one fixed width, for dense lists where buttons swap labels.
    compact: Boolean = false,
    // The one to choose: filled with the accent.
    filled: Boolean = false,
    // Drawn either side of the label, centred on it, in the label's colour.
    leading: (@Composable (Color) -> Unit)? = null,
    trailing: (@Composable (Color) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    val canClick = enabled && !loading
    val accented = selected == true && canClick && !danger
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val borderColor =
        when {
            focused -> MaterialTheme.dockColors.focus
            filled && canClick -> MaterialTheme.colorScheme.primary
            accented -> MaterialTheme.dockColors.highlight.copy(alpha = BUTTON_BORDER_ALPHA)
            else -> MaterialTheme.colorScheme.outline
        }
    // Keeps the D-pad's focus while it works: a button that cannot be focused hands it to the tabs.
    val action =
        if (selected != null) {
            Modifier.selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled || loading,
                role = Role.RadioButton,
                onClick = { if (canClick) onClick() },
            )
        } else {
            Modifier.clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled || loading,
                role = Role.Button,
                onClick = { if (canClick) onClick() },
            )
        }
    Box(
        modifier =
            modifier
                .then(if (compact) Modifier.width(64.dp) else Modifier.widthIn(min = 72.dp))
                .height(30.dp)
                .clip(shape)
                .background(
                    when {
                        filled && canClick -> MaterialTheme.colorScheme.primary
                        focused -> MaterialTheme.dockColors.focusBg
                        else -> bg
                    },
                ).border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = shape)
                .focusGap(focused && filled && canClick, ring = 2.dp, shape)
                .then(action)
                .semantics { if (!canClick) disabled() }
                .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val labelColour =
            when {
                loading -> Color.Transparent
                !enabled -> MaterialTheme.dockColors.textMuted
                danger -> MaterialTheme.dockColors.dangerLabel
                filled -> MaterialTheme.colorScheme.onPrimary
                else -> MaterialTheme.colorScheme.onSurface
            }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            leading?.invoke(labelColour)
            // Keep label in composition (invisible) so width stays stable while the spinner shows.
            Text(label, color = labelColour, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = CenteredLabel)
            trailing?.invoke(labelColour)
        }
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = 2.dp,
            )
        }
    }
}

/** A line just inside a filled button's focus ring, [ring] wide, so the ring stands apart from the fill. */
@Composable
internal fun Modifier.focusGap(
    visible: Boolean,
    ring: Dp,
    shape: Shape,
): Modifier = if (visible) border(ring + 1.25.dp, MaterialTheme.dockColors.focusGap, shape) else this

// The inherited body line height is taller than a compact button's content area and pushes the label low.
internal val CenteredLabel =
    TextStyle(
        fontFamily = Inter,
        lineHeight = 16.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )

// Accent and danger buttons are outlines; these mute them slightly against the surface.
private const val BUTTON_BORDER_ALPHA = 0.8f

/** [Primary] is the screen's main action, [Danger] a destructive one. */
internal enum class ButtonKind { Plain, Primary, Danger }

@Composable
internal fun SettingsButton(
    text: String,
    kind: ButtonKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    val primary = kind == ButtonKind.Primary
    val danger = kind == ButtonKind.Danger
    // The main action is the one filled button, so it stays filled under focus and only gains the focus ring.
    val fill =
        when {
            primary -> MaterialTheme.colorScheme.primary
            focused -> MaterialTheme.dockColors.focusBg
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
    val borderColor =
        when {
            focused -> MaterialTheme.dockColors.focus
            primary -> MaterialTheme.colorScheme.primary.copy(alpha = BUTTON_BORDER_ALPHA)
            else -> MaterialTheme.colorScheme.outline
        }
    val textColor =
        when {
            primary -> MaterialTheme.colorScheme.onPrimary
            danger -> MaterialTheme.dockColors.dangerLabel
            else -> MaterialTheme.colorScheme.onSurface
        }
    Box(
        modifier =
            modifier
                .widthIn(min = 72.dp)
                .height(30.dp)
                .clip(shape)
                .background(fill)
                .border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = shape)
                .focusGap(focused && primary, ring = 2.dp, shape)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onClick() }
                .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = CenteredLabel)
    }
}
