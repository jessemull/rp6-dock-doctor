package com.odininputmirror.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.odininputmirror.R
import com.odininputmirror.ui.profile.RawNavGate
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay

internal const val WINDOW_FOCUS_ATTEMPTS = 10
internal const val WINDOW_FOCUS_RETRY_MS = 30L

/** Below the select when it fits, above it otherwise, left edges aligned. */
private object BelowOrAbove : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gap = anchorBounds.height / 8
        val below = anchorBounds.bottom + gap
        val y =
            if (below + popupContentSize.height <= windowSize.height) {
                below
            } else {
                (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
            }
        val x = anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/** Sends what the activity injects to the menu or dialog this is in, for as long as that is the one on top. */
@Composable
internal fun TakesInjectedKeys() {
    val bridge = LocalGamepadBridge.current
    val root = LocalView.current.rootView
    DisposableEffect(bridge, root) {
        bridge.addWindow(root)
        onDispose { bridge.removeWindow(root) }
    }
}

/**
 * While the mapping screen navigates from the raw stream, what Android delivers to a menu or dialog is
 * the same press again, remapped.
 */
internal fun Modifier.dropsRawPadKeys(): Modifier =
    onPreviewKeyEvent { isFromPad(it.nativeKeyEvent) && RawNavGate.shared.shouldDrop() }

/** Tighter than Material's menu: 4dp top and bottom, 32dp items, flat surface with a hairline. */
@Composable
internal fun ControllerMenu(
    width: Dp,
    onDismiss: () -> Unit,
    maxWidth: Dp = width * 2,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Popup(
        popupPositionProvider = BelowOrAbove,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        TakesInjectedKeys()
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.MENU)
                    .padFaceKeys()
                    .width(IntrinsicSize.Max)
                    .widthIn(min = width, max = maxWidth)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .padding(4.dp)
                    .dropsRawPadKeys()
                    .focusGroup(),
        ) { content() }
    }
}

@Composable
internal fun ControllerMenuItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusFirst: Boolean = false,
    // Set on an option of a choice, for screen readers; null for an item that is not one.
    selected: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val requester = remember { FocusRequester() }
    val shape = RoundedCornerShape(4.dp)
    if (focusFirst && enabled) {
        // The popup window takes focus a few frames after it opens; keep asking until it sticks.
        LaunchedEffect(Unit) {
            repeat(WINDOW_FOCUS_ATTEMPTS) {
                if (focused) return@LaunchedEffect
                // requestFocus throws while the node is not attached; the D-pad still reaches it.
                runCatching { requester.requestFocus() }
                delay(WINDOW_FOCUS_RETRY_MS)
            }
        }
    }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .focusRequester(requester)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(1.dp, if (focused) MaterialTheme.dockColors.focus else Color.Transparent, shape)
                .semantics {
                    if (selected != null) {
                        this.selected = selected
                        role = Role.RadioButton
                    }
                }.clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

internal enum class Presence { Connected, Away }

@Composable
internal fun ControllerMenuLabel(
    name: String,
    selected: Boolean,
    // Null for an option that is not a controller, such as Automatic.
    presence: Presence?,
    // A second, muted line under the name; wraps rather than truncating.
    note: String? = null,
    // For an option that cannot be chosen.
    muted: Boolean = false,
    // In percent; null shows no battery.
    battery: Int? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (presence != null) PresenceIndicator(away = presence == Presence.Away)
        Column(Modifier.weight(1f).padding(vertical = if (note != null) 6.dp else 0.dp)) {
            Text(
                name,
                color = if (muted) MaterialTheme.dockColors.textMuted else MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (note != null) {
                Text(
                    note,
                    color = MaterialTheme.dockColors.textMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                )
            }
        }
        if (battery != null) BatteryIcon(battery)
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.dockColors.statusGood,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * The closed select: 30dp, the row's value, and a drop arrow. It stays focusable while disabled so
 * D-pad navigation does not skip it; [onClick] decides whether it opens.
 */
@Composable
internal fun SelectBox(
    label: String,
    muted: Boolean,
    enabled: Boolean,
    interaction: MutableInteractionSource,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    presence: Presence? = null,
    // In percent; null shows no battery.
    battery: Int? = null,
    // What the select chooses, as a darker section at its start, inside the same outline.
    prefix: String? = null,
    arrowDescription: String = stringResource(R.string.controllers_open_pad_list),
) {
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier =
            modifier
                .height(30.dp)
                .focusRequester(focusRequester)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).clickable(
                    indication = null,
                    interactionSource = interaction,
                    role = Role.DropdownList,
                    onClick = onClick,
                ).semantics { if (!enabled) disabled() }
                // The arrow's glyph sits ~6dp inside its box, so 6dp here reads as the 12dp at the start.
                .padding(start = if (prefix != null) 0.dp else 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix != null) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .background(MaterialTheme.dockColors.borderStrong)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    prefix,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = CenteredLabel,
                )
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
            Spacer(Modifier.width(12.dp))
        }
        if (presence != null) {
            PresenceIndicator(away = presence == Presence.Away, modifier = Modifier.padding(end = 8.dp))
        }
        Text(
            text = label,
            color = if (muted) MaterialTheme.dockColors.textMuted else MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // The name gives way to it, never the other way round.
        if (battery != null) BatteryIcon(battery, Modifier.padding(start = 8.dp, end = 2.dp))
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = arrowDescription,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.dockColors.textMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Green = assigned and online. Amber = assigned but offline (slot still remembers it). */
@Composable
internal fun PresenceIndicator(
    away: Boolean,
    modifier: Modifier = Modifier,
) {
    val color = if (away) MaterialTheme.dockColors.statusWait else MaterialTheme.dockColors.statusGood
    // The colour is all that shows it, so a screen reader is told in words.
    val presence =
        stringResource(if (away) R.string.controllers_presence_away else R.string.dock_controller_connected)
    Box(
        modifier =
            modifier
                .semantics { contentDescription = presence }
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, color.copy(alpha = 0.45f), CircleShape),
    )
}
