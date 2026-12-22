package com.odininputmirror.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.ui.PromptGlyph
import com.odininputmirror.ui.promptFontFamily
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay

/** The PromptFont glyph for a control, as it is marked on the pad. */
internal fun glyphFor(icon: SlotIcon): String =
    when (icon) {
        SlotIcon.A -> PromptGlyph.A
        SlotIcon.B -> PromptGlyph.B
        SlotIcon.X -> PromptGlyph.X
        SlotIcon.Y -> PromptGlyph.Y
        SlotIcon.LEFT_BUMPER -> PromptGlyph.LEFT_BUMPER
        SlotIcon.RIGHT_BUMPER -> PromptGlyph.RIGHT_BUMPER
        SlotIcon.LEFT_TRIGGER -> PromptGlyph.LEFT_TRIGGER
        SlotIcon.RIGHT_TRIGGER -> PromptGlyph.RIGHT_TRIGGER
        SlotIcon.DPAD_UP -> PromptGlyph.DPAD_UP
        SlotIcon.DPAD_DOWN -> PromptGlyph.DPAD_DOWN
        SlotIcon.DPAD_LEFT -> PromptGlyph.DPAD_LEFT
        SlotIcon.DPAD_RIGHT -> PromptGlyph.DPAD_RIGHT
        SlotIcon.LEFT_STICK_UP -> PromptGlyph.LEFT_STICK_UP
        SlotIcon.LEFT_STICK_DOWN -> PromptGlyph.LEFT_STICK_DOWN
        SlotIcon.LEFT_STICK_LEFT -> PromptGlyph.LEFT_STICK_LEFT
        SlotIcon.LEFT_STICK_RIGHT -> PromptGlyph.LEFT_STICK_RIGHT
        SlotIcon.LEFT_STICK_CLICK -> PromptGlyph.LEFT_STICK_CLICK
        SlotIcon.RIGHT_STICK_UP -> PromptGlyph.RIGHT_STICK_UP
        SlotIcon.RIGHT_STICK_DOWN -> PromptGlyph.RIGHT_STICK_DOWN
        SlotIcon.RIGHT_STICK_LEFT -> PromptGlyph.RIGHT_STICK_LEFT
        SlotIcon.RIGHT_STICK_RIGHT -> PromptGlyph.RIGHT_STICK_RIGHT
        SlotIcon.RIGHT_STICK_CLICK -> PromptGlyph.RIGHT_STICK_CLICK
        SlotIcon.VIEW -> PromptGlyph.VIEW
        SlotIcon.MENU -> PromptGlyph.MENU
    }

/**
 * A control drawn as it is marked on the pad. The face buttons keep the colours they are printed in;
 * everything else is one ink, or the accent when [lit].
 */
@Composable
internal fun ControlGlyph(
    icon: SlotIcon,
    size: Dp = 30.dp,
    fontSize: TextUnit = 26.sp,
    lit: Boolean = false,
) {
    val colour = if (lit) MaterialTheme.dockColors.highlight else printedColour(icon)
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(if (lit) MaterialTheme.dockColors.highlight.copy(alpha = 0.16f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyphFor(icon), color = colour, fontFamily = promptFontFamily(), fontSize = fontSize)
    }
}

/** The colour a control is printed in: the face buttons keep theirs, everything else is one ink. */
@Composable
@ReadOnlyComposable
internal fun printedColour(icon: SlotIcon): Color =
    when (icon) {
        SlotIcon.A -> Color(0xFF6CC24A)
        SlotIcon.B -> Color(0xFFE5484D)
        SlotIcon.X -> Color(0xFF3E7BFA)
        SlotIcon.Y -> Color(0xFFF2C037)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/** A D-pad-reachable button for the profile screens. */
@Composable
internal fun ProfileButton(
    text: String,
    background: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) MaterialTheme.dockColors.focusBg else background)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp),
                ).clickable(interactionSource = interaction, indication = null) { onClick() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The node [AnchorFocus] is trying to land on, plus whether that node is actually focused.
 *
 * [FocusRequester.requestFocus] returns success as soon as the node exists, including when the previous
 * owner was just destroyed and the focus never arrives. [observed] is set from the node's own
 * `onFocusChanged`, which is the same signal [com.odininputmirror.ui.MirrorScreen] waits on.
 */
internal class FocusAnchor {
    val requester = FocusRequester()

    @Volatile
    var observed: Boolean = false
}

/**
 * Put the D-pad's focus on [anchor] when a screen opens or its panel changes.
 *
 * The handheld opens windows in Touch input mode, where requestFocus() is a silent no-op, so the mode
 * is left first and the request retried across a few frames. The loop stops when the anchor node
 * reports focus, not when requestFocus() returns.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun AnchorFocus(
    anchor: FocusAnchor,
    key: Any?,
    enabled: Boolean = true,
) {
    val inputModeManager = LocalInputModeManager.current
    LaunchedEffect(key, enabled) {
        if (!enabled) return@LaunchedEffect
        // A panel change reuses this anchor. The previous node may still be marked focused until it
        // leaves the tree; clear that so the new node has to take focus itself.
        anchor.observed = false
        repeat(24) {
            if (anchor.observed) return@LaunchedEffect
            inputModeManager.requestInputMode(InputMode.Keyboard)
            runCatching { anchor.requester.requestFocus() }
            delay(50)
        }
    }
}

internal fun Modifier.anchoredBy(anchor: FocusAnchor): Modifier =
    focusRequester(anchor.requester).onFocusChanged {
        anchor.observed =
            it.isFocused
    }
