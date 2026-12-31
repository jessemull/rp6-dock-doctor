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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.profile.FocusAnchor
import com.odininputmirror.ui.profile.anchoredBy
import com.odininputmirror.ui.theme.dockColors

@Composable
internal fun HelpBackArrow(
    onClick: () -> Unit,
    anchor: FocusAnchor,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            Modifier
                .testTag(TestIds.BACK_ARROW)
                .size(30.dp)
                .anchoredBy(anchor)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape,
                ).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.help_back),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun HelpTopicRow(
    label: String,
    modifier: Modifier = Modifier,
    anchor: FocusAnchor? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (anchor != null) Modifier.anchoredBy(anchor) else Modifier)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else Color.Transparent,
                    shape = shape,
                    // Ahead of clickable: it reports the focus targets that follow it.
                ).onFocusChanged { if (it.isFocused) onFocused?.invoke() }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun HelpBody(text: String) {
    // A blank line in the copy starts a new paragraph.
    Column(verticalArrangement = Arrangement.spacedBy(HelpParagraphGap)) {
        text.split("\n\n").forEach { paragraph ->
            Text(
                paragraph,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
internal fun HelpSetting(
    title: String,
    body: String,
    divider: Boolean = true,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = if (divider) 4.dp else 0.dp),
    ) {
        if (divider) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline),
            )
            Spacer(Modifier.height(10.dp))
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(HelpParagraphGap))
        HelpBody(body)
    }
}

internal data class HelpBadge(
    val label: String,
    val tone: StatusTone,
    val meaning: String,
)

/** One status heading over a panel laid out like the Dock tab's status table: dot and state, then meaning. */
@Composable
internal fun HelpBadgeGroup(
    title: String,
    badges: List<HelpBadge>,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
        )
        SettingsGroup {
            badges.forEachIndexed { index, badge ->
                if (index > 0) SettingsGroupDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(
                        modifier = Modifier.width(StatusColumn),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(badge.tone, 8.dp)
                        Spacer(Modifier.width(8.dp))
                        // Progress states end in an ellipsis on the Dock tab; in a list it reads as cut-off text.
                        Text(
                            badge.label.removeSuffix("…"),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 16.sp,
                        )
                    }
                    Text(
                        badge.meaning,
                        color = MaterialTheme.dockColors.textMuted,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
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

private val HelpParagraphGap = 8.dp
