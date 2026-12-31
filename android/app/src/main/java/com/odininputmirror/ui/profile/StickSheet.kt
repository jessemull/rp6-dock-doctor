package com.odininputmirror.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections
import com.odininputmirror.ui.ControllerMenu
import com.odininputmirror.ui.ControllerMenuItem
import com.odininputmirror.ui.theme.dockColors

/**
 * A stick's parts, its press and each way it is pushed, as a compact menu on the tile. Each row names
 * the part and what it does now. A on a row opens the choice list for that part; B or a tap outside
 * closes the menu.
 */
@Composable
internal fun StickMenu(
    press: GamepadRole,
    remap: RemapUiState,
    onOpen: (RoleTarget) -> Unit,
    onClose: () -> Unit,
) {
    val parts =
        listOfNotNull(RoleTarget(press).takeIf { press in remap.rows }) +
            stickDirections(press).filter { it in remap.choices }
    ControllerMenu(width = STICK_MENU_WIDTH, onDismiss = onClose, maxWidth = STICK_MENU_WIDTH) {
        parts.forEachIndexed { index, part ->
            val acts = remap.remaps.targetOf(part)
            val changed = acts != part
            ControllerMenuItem(
                onClick = { onOpen(part) },
                modifier = Modifier.testTag(stickPartTag(part)),
                focusFirst = index == 0,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stickPartName(part),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Text(
                        choiceName(acts),
                        modifier = Modifier.weight(1f),
                        color =
                            if (changed) MaterialTheme.dockColors.statusGood else MaterialTheme.dockColors.textMuted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (changed) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.dockColors.statusGood,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun stickPartTag(part: RoleTarget): String = "stick:${part.role.name}:${part.direction}"

private val STICK_MENU_WIDTH = 196.dp
