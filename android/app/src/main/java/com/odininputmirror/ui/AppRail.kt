package com.odininputmirror.ui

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.theme.Palette

enum class RailTab(val label: String) {
    Dock("Dock"),
    Gestures("Gestures"),
    Controllers("Controllers"),
    Extras("Extras"),
    Emulators("Emulators"),
    Settings("Settings"),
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
        modifier = modifier
            .width(152.dp)
            .fillMaxHeight()
            .background(Palette.surface)
            .focusGroup()
            .padding(vertical = 10.dp),
    ) {
        // Brand — not a tab. Icon sized to the wordmark column; no plate.
        val density = LocalDensity.current
        var wordmarkHeightPx by remember { mutableStateOf(0) }
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            if (wordmarkHeightPx > 0) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_mark),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    colorFilter = ColorFilter.tint(Palette.accent),
                    modifier = Modifier
                        .offset(y = with(density) { 1.toDp() })
                        .height(with(density) { (wordmarkHeightPx - 8).coerceAtLeast(1).toDp() })
                        // Mark is landscape (~5:4); lock height to DOCK+Doctor, derive width.
                        .aspectRatio(1.2f, matchHeightConstraintsFirst = true),
                )
            }
            Column(
                modifier = Modifier.onSizeChanged { wordmarkHeightPx = it.height },
            ) {
                Text(
                    "DOCK",
                    color = Palette.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    // letterSpacing pads each glyph; nudge left so the D lines up with Doctor.
                    letterSpacing = 3.sp,
                    lineHeight = 12.sp,
                    modifier = Modifier.offset(x = (-1.5).dp),
                )
                Text(
                    "Doctor",
                    color = Palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.offset(y = (-1).dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .padding(horizontal = 14.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.border),
        )
        Spacer(Modifier.height(4.dp))

        RailTab.entries.forEach { tab ->
            val active = tab == selected
            val interaction = remember(tab) { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
            val requester = tabFocus[tab]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(end = 8.dp)
                    .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                    .clip(shape)
                    .border(
                        width = if (focused) 2.dp else 0.dp,
                        color = if (focused) Palette.focus else Palette.surface,
                        shape = shape,
                    )
                    .background(
                        when {
                            active -> Palette.accentSoft
                            focused -> Palette.focusBg
                            else -> Palette.surface
                        },
                    )
                    .clickable(interactionSource = interaction, indication = null) {
                        onSelect(tab)
                        requester?.let { runCatching { it.requestFocus() } }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Selected swatch: full row height (not a mid-row stub).
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(if (active) Palette.accent else Palette.surface),
                )
                Text(
                    tab.label,
                    color = when {
                        active -> Palette.accent
                        focused -> Palette.focus
                        else -> Palette.textSecondary
                    },
                    fontSize = 15.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(start = 12.dp, top = 11.dp, bottom = 11.dp),
                )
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
    val context = LocalContext.current
    // Right stick free-scroll (MainActivity.scrollConsumer). Must be registered per visible pane.
    DisposableEffect(scroll) {
        val activity = context.findMainActivity()
        activity?.scrollConsumer = { delta -> scroll.dispatchRawDelta(delta) }
        onDispose {
            if (activity?.scrollConsumer != null) activity.scrollConsumer = null
        }
    }
    Column(
        modifier = modifier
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
    Text(text, color = Palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
internal fun SegmentedTwo(
    leftLabel: String,
    rightLabel: String,
    leftSelected: Boolean,
    enabled: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsButton(
            leftLabel,
            if (leftSelected) Palette.accentSoft else Palette.surface,
            onClick = { if (enabled && !leftSelected) onLeft() },
        )
        SettingsButton(
            rightLabel,
            if (!leftSelected) Palette.accentSoft else Palette.surface,
            onClick = { if (enabled && leftSelected) onRight() },
        )
    }
}

@Composable
internal fun ActionRow(title: String, description: String, actionLabel: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.surface)
            .border(1.dp, Palette.border)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(description, color = Palette.textSecondary, fontSize = 12.sp)
        }
        SettingsButton(actionLabel, Palette.accentSoft, onAction)
    }
}

/** Fixed-geometry toggle: same size on/off; color only. */
@Composable
internal fun FixedToggle(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val track = if (checked) Palette.accent else Palette.borderStrong
    val thumb = if (checked) Palette.screen else Palette.textSecondary
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) track else track.copy(alpha = 0.4f))
            // Decorative only: the SettingRow owns focus so D-pad Down walks rows, not the thumb.
            .focusProperties { canFocus = false }
            .clickable(enabled = enabled, indication = null, interactionSource = remember { MutableInteractionSource() }) {
                onCheckedChange(!checked)
            }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (enabled) thumb else thumb.copy(alpha = 0.5f)),
        )
    }
}
