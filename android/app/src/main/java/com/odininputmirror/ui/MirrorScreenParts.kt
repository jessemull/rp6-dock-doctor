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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.ui.theme.Palette

// The pieces MirrorScreen lays out: status furniture, the two controller cards, a settings row,
// and the one button that starts or stops everything.

@Composable
internal fun Header(
    enabled: Boolean,
    docked: Boolean,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Dock Doctor", color = Palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Palette.accent, strokeWidth = 2.dp)
            }
        }
        // Quiet chips — not panic ACTIVE/DOCKED pills.
        Text(
            buildString {
                append(if (enabled) "Mirror on" else "Mirror off")
                append(" · ")
                append(if (docked) "Docked" else "Undocked")
            },
            color = Palette.textMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun SectionHeader(title: String, description: String? = null) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, color = Palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (description != null) {
            Spacer(Modifier.height(2.dp))
            // Default Compose lineHeight is ~1.5× and looks like two unrelated lines when copy wraps.
            Text(
                description,
                color = Palette.textMuted,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
    }
}

// The way into Settings. Focusable like every other control, so Up from the cards reaches it.
@Composable
internal fun SettingsGear(onClick: () -> Unit, focusRequester: FocusRequester) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(40.dp)
            .focusRequester(focusRequester)
            .clip(CircleShape)
            .background(if (focused) Palette.focusBg else Palette.surface)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Palette.focus else Palette.border,
                shape = CircleShape,
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = "Settings" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Settings,
            contentDescription = null,
            tint = if (focused) Palette.focus else Palette.textSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun StatusPill(text: String, on: Boolean) {
    Text(
        text = text,
        color = if (on) Palette.accent else Palette.danger,
        fontSize = 12.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) Palette.accentSoft else Palette.dangerSoft)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
internal fun DeviceCard(
    modifier: Modifier,
    title: String,
    device: ControllerDevice?,
    hint: String,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    // True when the user has captured a mapping for THIS controller. Drives the green outline and
    // the badge — the card says so at a glance instead of spelling it out in a line of text.
    hasCustomMapping: Boolean = false,
    // True when the controller carries an untouched database default instead: badge only, no green.
    hasSeededMapping: Boolean = false,
    // Where the controller's profile came from ("Database: …", "Your profile"…); null hides the line.
    profileStatus: String? = null,
    onEditMapping: (() -> Unit)? = null,
    // This card's controller is the pinned favourite: gold outline, and the star filled in.
    favorite: Boolean = false,
    // Null hides the star (the local card, or an external card with nothing to pin).
    onToggleFavorite: (() -> Unit)? = null,
) {
    val selected = device != null
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    val showMapping = onEditMapping != null && selected
    val hasActions = showMapping || onToggleFavorite != null
    // The buttons sit INSIDE the card, and the D-pad's geometric search only looks past the focused
    // node's edges — so from the card, Down skipped straight over them to the row below. Wire the
    // way in and back out by hand.
    val cardFocus = remember { FocusRequester() }
    val firstActionFocus = remember { FocusRequester() }
    // Box only so the badge can sit over the corner; the card itself is still the Column below.
    Box(modifier = modifier) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .heightIn(min = 164.dp)
            .clip(shape)
            .background(
                when {
                    // Only the border turns gold on a focused favourite; a gold fill read as too much.
                    focused -> Palette.focusBg
                    selected -> Palette.surfaceRaised
                    else -> Palette.surface
                },
            )
            .border(
                // Focus still wins: it is transient and tells you where you are, while the favourite
                // and mapping outlines are standing properties of the controller. Favourite outranks
                // mapping because it changes what gets mirrored at all; the badge still says "mapped".
                width = if (focused || favorite || hasCustomMapping) 2.dp else 1.dp,
                color = when {
                    focused && favorite -> Palette.favoriteFocus
                    focused -> Palette.focus
                    favorite -> Palette.favorite
                    hasCustomMapping -> Palette.custom
                    selected -> Palette.borderStrong
                    else -> Palette.border
                },
                shape = shape,
            )
            .focusRequester(cardFocus)
            .focusProperties { if (hasActions) down = firstActionFocus }
            // Always present: adding and removing it changes the focus tree, and doing that under a
            // focused child crashes Compose. A card with buttons inside must keep a constant onClick
            // and [enabled] for the same reason.
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && onClick != null,
            ) { onClick?.invoke() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("🎮", fontSize = 36.sp)
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color(0xFFC8DCFA), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(hint, color = Palette.textMuted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = device?.name ?: "No device",
            color = if (selected) Palette.textPrimary else Palette.textMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (profileStatus != null && selected) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = profileStatus,
                color = Palette.textMuted,
                fontSize = 11.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (hasActions) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showMapping) {
                    // The only way into the controller setup, so the D-pad has to be able to land on it.
                    CardAction(
                        text = "Set Up Controls",
                        ink = Palette.custom,
                        fill = Palette.customSoft,
                        active = hasCustomMapping,
                        onClick = { onEditMapping?.invoke() },
                        focusRequester = firstActionFocus,
                        // Up returns to the card only when it can take focus (a pinned card can't).
                        up = if (onClick != null) cardFocus else FocusRequester.Default,
                    )
                }
                if (onToggleFavorite != null) {
                    CardAction(
                        text = if (favorite) "Controllers · P1" else "Controllers",
                        ink = Palette.favorite,
                        fill = Palette.favoriteSoft,
                        active = favorite,
                        onClick = onToggleFavorite,
                        focusInk = if (favorite) Palette.favoriteFocus else Palette.focus,
                        focusFill = if (favorite) Palette.favoriteFocusBg else Palette.focusBg,
                        focusRequester = if (showMapping) null else firstActionFocus,
                        up = if (onClick != null) cardFocus else FocusRequester.Default,
                    )
                }
            }
        }
    }

        // Mutually exclusive by construction: seeded means untouched, and the first edit converts it
        // to custom. Green says "yours", the accent blue says "came with the controller".
        when {
            hasCustomMapping ->
                MappingBadge("CUSTOM MAPPING", Palette.custom, Palette.customSoft, Modifier.align(Alignment.TopEnd))
            hasSeededMapping ->
                MappingBadge("DEFAULT", Palette.accent, Palette.accentSoft, Modifier.align(Alignment.TopEnd))
        }
    }
}

// A small button inside a card, with its own focus source separate from the card's so the D-pad can
// land on it and show that it has. [ink]/[fill] colour it while [active].
@Composable
private fun CardAction(
    text: String,
    ink: Color,
    fill: Color,
    active: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    up: FocusRequester = FocusRequester.Default,
    focusInk: Color = Palette.focus,
    focusFill: Color = Palette.focusBg,
) {
    val ownFocus = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            // Same chain shape every time, for the reason the card's clickable is never removed.
            .focusRequester(focusRequester ?: ownFocus)
            .focusProperties { this.up = up }
            .clip(shape)
            .background(
                when {
                    focused -> focusFill
                    active -> fill
                    else -> Palette.surface
                },
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> focusInk
                    active -> ink
                    else -> Palette.border
                },
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = if (active && !focused) ink else Palette.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// Floats over the card's top-right corner rather than sitting in its flow, so a controller that
// carries a custom mapping is legible before reading a word of the card — and so the badge costs the
// card no height. Inset from the corner rather than flush against it: a pill hard up against a
// rounded border reads as a rendering mistake.
@Composable
internal fun MappingBadge(text: String, ink: Color, fill: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(10.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(fill)
            .border(1.dp, ink, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            color = ink,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Compact health tone for Dock status rows (dot + label; never color alone). */
internal enum class StatusTone { Good, Wait, Off, Bad }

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
    val titleColWidth = remember(items, textMeasurer, density) {
        if (items.isEmpty()) {
            0.dp
        } else {
            with(density) {
                // Slack covers measurer undershoot + italic/descender ink overhang (Display's y).
                items.maxOf { item ->
                    textMeasurer.measure(text = item.title, style = titleStyle).size.width
                }.toDp() + 10.dp
            }
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.border, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            val (toneColor, toneSoft) = when (item.tone) {
                StatusTone.Good -> Palette.statusGood to Palette.statusGoodSoft
                StatusTone.Wait -> Palette.statusWait to Palette.statusWaitSoft
                StatusTone.Bad -> Palette.statusBad to Palette.statusBadSoft
                StatusTone.Off -> Palette.statusOff to Palette.statusOffSoft
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    item.title,
                    color = Palette.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(titleColWidth),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(toneSoft.copy(alpha = 0.55f))
                        .border(1.dp, toneColor.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(toneColor),
                    )
                    Text(
                        item.label,
                        color = toneColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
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
    // Always focusable so D-pad can walk greyed rows (e.g. Extras children when master is off).
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clip(shape)
            .background(if (focused) Palette.focusBg else Palette.surface)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Palette.focus else Palette.border,
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null) {
                if (enabled) onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                title,
                color = if (enabled) Palette.textPrimary else Palette.textMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                color = if (enabled) Palette.textSecondary else Palette.textMuted,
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
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.border, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(2.dp))
            Text(description, color = Palette.textSecondary, fontSize = 12.sp, lineHeight = 15.sp)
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
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    val canClick = enabled && !loading
    val bg = when {
        !canClick && !loading -> Palette.surfaceRaised
        danger -> Palette.dangerSoft
        accent -> Palette.accentSoft
        else -> Palette.surfaceRaised
    }
    Box(
        modifier = Modifier
            .widthIn(min = 72.dp)
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (focused) Palette.focusBg else bg)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Palette.focus else Palette.border,
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null, enabled = canClick) { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Keep label in composition (invisible) so width stays stable while the spinner shows.
        Text(
            label,
            color = when {
                loading -> Color.Transparent
                !enabled -> Palette.textMuted
                danger -> Palette.danger
                else -> Palette.textPrimary
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = Palette.accent,
                strokeWidth = 2.dp,
            )
        }
    }
}

@Composable
internal fun PrimaryButton(
    text: String,
    stop: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .focusRequester(focusRequester)
            .clip(shape)
            .background(if (stop) Color(0xFF56232B) else Color(0xFF11486A))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> Palette.focus
                    stop -> Color(0xFF8F3F4A)
                    else -> Palette.borderStrong
                },
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
    }
}
