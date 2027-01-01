package com.odininputmirror.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.ui.ControllerMenu
import com.odininputmirror.ui.ControllerMenuItem
import com.odininputmirror.ui.ControllerMenuLabel
import com.odininputmirror.ui.Presence
import com.odininputmirror.ui.SetupPadChoice
import com.odininputmirror.ui.theme.dockColors

/** Lights the pad switched to while testing, once it has been read. */
@Composable
internal fun ResumeTest(
    testing: Boolean,
    player: Int,
    test: TestUiState,
    onTesting: (Boolean) -> Unit,
) {
    val read = test.open && test.slots.isNotEmpty()
    LaunchedEffect(player, read) { if (testing && read) onTesting(true) }
}

internal fun List<SetupPadChoice>.shownName(
    player: Int,
    otherwise: String,
): String = firstOrNull { it.player == player }?.name ?: otherwise

/** The title as a select, or null when there is only one pad to set up. */
internal fun padPicker(
    name: String,
    pads: List<SetupPadChoice>,
    selectedPlayer: Int,
    onSelectPad: (Int) -> Unit,
    enabled: Boolean,
    focusable: Boolean = true,
): (@Composable () -> Unit)? {
    if (pads.size <= 1) return null
    return { PadTitle(name, pads, selectedPlayer, onSelectPad, enabled, focusable) }
}

/** The pad name, with a caret when more than one connected controller can be mapped. */
@Composable
private fun PadTitle(
    name: String,
    pads: List<SetupPadChoice>,
    selectedPlayer: Int,
    onSelectPad: (Int) -> Unit,
    enabled: Boolean,
    /** False leaves it to touch. */
    focusable: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val requester = remember { FocusRequester() }
    val shape = RoundedCornerShape(6.dp)
    Box {
        Row(
            modifier =
                Modifier
                    .asTitleLine()
                    .focusRequester(requester)
                    .focusProperties { canFocus = enabled && focusable }
                    .clip(shape)
                    .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                    .border(
                        width = if (focused) 2.dp else 0.dp,
                        color = if (focused) MaterialTheme.dockColors.focus else Color.Transparent,
                        shape = shape,
                    ).clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.DropdownList,
                    ) { open = true }
                    .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 19.sp,
                lineHeight = TITLE_LINE,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = stringResource(R.string.controller_setup_choose_controller),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(26.dp),
            )
        }
        if (open) {
            ControllerMenu(
                width = 220.dp,
                onDismiss = { open = false },
            ) {
                pads.forEach { pad ->
                    val selected = pad.player == selectedPlayer
                    ControllerMenuItem(
                        focusFirst = selected,
                        selected = selected,
                        onClick = {
                            open = false
                            if (!selected) onSelectPad(pad.player)
                        },
                    ) {
                        ControllerMenuLabel(
                            name = pad.name,
                            selected = selected,
                            presence = Presence.Connected,
                        )
                    }
                }
            }
        }
    }
}

/** The line heights of the other tabs' headers, so a title and the line under it sit as close here. */
internal val TITLE_LINE = 22.sp
internal val SUBTITLE_LINE = 16.sp

/** Takes up one title line however tall it is, so a control beside or in the title does not push the subtitle down. */
internal fun Modifier.asTitleLine() =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = minOf(placeable.height, TITLE_LINE.roundToPx())
        layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
    }
