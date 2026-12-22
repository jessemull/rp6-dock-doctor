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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.res.stringResource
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
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay

private const val MENU_FOCUS_ATTEMPTS = 10
private const val MENU_FOCUS_RETRY_MS = 30L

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

/** Tighter than Material's menu: 4dp top and bottom, 32dp items, flat surface with a hairline. */
@Composable
internal fun ControllerMenu(
    width: Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Popup(
        popupPositionProvider = BelowOrAbove,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier =
                Modifier
                    .width(IntrinsicSize.Max)
                    .widthIn(min = width, max = width * 2)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .padding(4.dp)
                    .focusGroup(),
        ) { content() }
    }
}

@Composable
internal fun ControllerMenuItem(
    onClick: () -> Unit,
    enabled: Boolean = true,
    focusFirst: Boolean = false,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val requester = remember { FocusRequester() }
    val shape = RoundedCornerShape(4.dp)
    if (focusFirst && enabled) {
        // The popup window takes focus a few frames after it opens; keep asking until it sticks.
        LaunchedEffect(Unit) {
            repeat(MENU_FOCUS_ATTEMPTS) {
                if (focused) return@LaunchedEffect
                runCatching { requester.requestFocus() }
                delay(MENU_FOCUS_RETRY_MS)
            }
        }
    }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .focusRequester(requester)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(1.dp, if (focused) MaterialTheme.dockColors.focus else Color.Transparent, shape)
                .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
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
    pressed: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (presence != null) PresenceIndicator(away = presence == Presence.Away)
        Text(
            name,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (pressed) {
            Text(
                stringResource(R.string.controllers_pressed),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.dockColors.highlight,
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
                ).clickable(indication = null, interactionSource = interaction, onClick = onClick)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = stringResource(R.string.controllers_open_pad_list),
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
    Box(
        modifier =
            modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, color.copy(alpha = 0.45f), CircleShape),
    )
}
