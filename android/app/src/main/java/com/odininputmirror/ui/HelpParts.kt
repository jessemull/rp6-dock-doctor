package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.profile.FocusAnchor
import com.odininputmirror.ui.profile.anchoredBy
import com.odininputmirror.ui.theme.dockColors

@Composable
internal fun HelpScrollColumn(
    spacing: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    RightStickScroll(LocalGamepadBridge.current, scroll)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .focusGroup()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
    }
}

@Composable
internal fun HelpBackArrow(
    onClick: () -> Unit,
    anchor: FocusAnchor,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier =
            Modifier
                .size(32.dp)
                .anchoredBy(anchor)
                .clip(CircleShape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surface)
                .border(
                    1.dp,
                    if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    CircleShape,
                ).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.help_back),
            tint = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun HelpTopicRow(
    label: String,
    anchor: FocusAnchor? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (anchor != null) Modifier.anchoredBy(anchor) else Modifier)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surface)
                .border(1.dp, if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline, shape)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .focusable(interactionSource = interaction)
                .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.dockColors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun HelpBody(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
}

@Composable
internal fun HelpSetting(
    title: String,
    body: String,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
    ) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline),
        )
        Spacer(Modifier.height(10.dp))
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        HelpBody(body)
    }
}

private const val PILL_ID = "pill"

// Matches StatusBadge's text so the inline placeholder is the pill's size.
private val pillTextStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 11.sp)

internal data class HelpBadge(
    val label: String,
    val tone: StatusTone,
    val meaning: String,
)

/** One status heading and a line per state: one block of text that starts with the state's pill. */
@Composable
internal fun HelpBadgeGroup(
    title: String,
    badges: List<HelpBadge>,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Without an explicit lineHeight the theme's 24sp leading pads the heading well past the list gaps.
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 16.sp,
        )
        val density = LocalDensity.current
        val textMeasurer = rememberTextMeasurer()
        val pillStyle = LocalTextStyle.current.merge(pillTextStyle)
        badges.forEach { badge ->
            // Progress states end in an ellipsis on the Dock tab; in a list it reads as cut-off text.
            val label = badge.label.removeSuffix("…")
            val labelSize =
                remember(label, textMeasurer, pillStyle) {
                    textMeasurer.measure(text = label, style = pillStyle, softWrap = false, maxLines = 1).size
                }
            // StatusBadge pads 8dp each side and 3dp top and bottom, plus 2dp of slack for rounding.
            val pill =
                with(density) {
                    Placeholder(
                        width = (labelSize.width.toDp() + 18.dp).toSp(),
                        height = (labelSize.height.toDp() + 6.dp).toSp(),
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    )
                }
            Text(
                buildAnnotatedString {
                    appendInlineContent(PILL_ID, label)
                    append(" ")
                    append(badge.meaning)
                },
                inlineContent =
                    mapOf(
                        PILL_ID to
                            InlineTextContent(pill) { StatusBadge(label, badge.tone, overflow = TextOverflow.Visible) },
                    ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun HelpStep(
    number: Int,
    text: String,
) {
    HelpBody("$number. $text")
}
