package com.odininputmirror.ui.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.WizardStep
import com.odininputmirror.ui.RowAction
import com.odininputmirror.ui.theme.dockColors

/** What Press to Map can be asked to do from its buttons, its confirmation window, and Back. */
class MappingActions(
    /** Switch from mapping to navigating. */
    val onPause: () -> Unit = {},
    /** Switch from navigating back to mapping. */
    val onResume: () -> Unit = {},
    /** The next step, mapping it. */
    val onSkip: () -> Unit = {},
    /** The previous step, mapping it. */
    val onBack: () -> Unit = {},
    val onRedo: (GamepadRole) -> Unit = {},
    /** Ask whether to save. */
    val onDone: () -> Unit = {},
    /** Close the question without answering it. */
    val onKeepGoing: () -> Unit = {},
    val onSave: () -> Unit = {},
)

/**
 * Press to Map's header: what to press and the line under it, with the way out on the right: Close when
 * it cannot run, nothing while saving, and Done otherwise. Mapping and navigating share it.
 */
@Composable
internal fun MappingHeader(
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
) {
    val blocker = wizard.blocker
    val done: @Composable () -> Unit = { DoneButton(wizard, focus, actions.mapping) }
    when {
        blocker != null ->
            Header(title = blocker.label(), subtitle = null) {
                RowAction(
                    stringResource(R.string.controller_setup_close),
                    actions.onCancelMapping,
                    Modifier.anchoredBy(focus),
                )
            }
        wizard.saved -> Header(title = stringResource(R.string.controller_setup_saving), subtitle = null)
        wizard.loading ->
            Header(
                title = stringResource(R.string.controller_setup_map_all),
                subtitle = null,
                reading = true,
                trailing = done,
            )
        else -> StepHeader(wizard, wizard.current, done)
    }
}

@Composable
private fun StepHeader(
    wizard: WizardUiState,
    step: WizardStep?,
    trailing: @Composable () -> Unit,
) {
    val navigating = wizard.paused && !wizard.confirming
    Header(
        title =
            when {
                step == null -> stringResource(R.string.controller_setup_pick_to_redo)
                navigating ->
                    stringResource(R.string.controller_setup_next_up, choiceName(RoleTarget(step.role, step.direction)))
                else -> stepTitle(step)
            },
        subtitle = null,
        trailing = trailing,
    )
    // One line, always there and the full width, so a notice replacing it never moves the drawing.
    val notice = wizard.wizard.notice
    Text(
        notice
            ?: stringResource(
                if (navigating) R.string.controller_setup_navigating_hint else R.string.controller_setup_mapping_hint,
            ),
        modifier = Modifier.padding(top = 2.dp),
        color = if (notice != null) MaterialTheme.colorScheme.error else MaterialTheme.dockColors.textMuted,
        fontSize = 13.sp,
        maxLines = 1,
    )
}

// The held control's mark and its bar, filled here frame by frame: the controller is only read every
// few frames. Each hold of the gesture refills it.
@Composable
private fun HoldMeter(
    held: CaptureResult,
    cycle: Int,
    cycleMs: Long,
) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        MarkText(pressedLabel(held), MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
        Spacer(Modifier.width(10.dp))
        val fill = remember { Animatable(0f) }
        LaunchedEffect(held, cycle) {
            fill.snapTo(0f)
            fill.animateTo(1f, tween(cycleMs.toInt().coerceAtLeast(1), easing = LinearEasing))
        }
        Bar(fill.value, MaterialTheme.dockColors.focus, 120)
    }
}

// Previous and Next: touch only while mapping, reachable by the controller while navigating.
@Composable
private fun StepButtons(
    wizard: WizardUiState,
    step: WizardStep?,
    focus: FocusAnchor,
    mapping: MappingActions,
    enabled: Boolean,
) {
    val navigating = wizard.paused && !wizard.confirming
    val touchOnly = if (navigating) Modifier else Modifier.focusProperties { canFocus = false }
    RowAction(
        stringResource(R.string.controller_setup_previous),
        mapping.onBack,
        touchOnly,
        enabled = enabled && wizard.wizard.index > 0,
        leading = { Caret(LEFT, it) },
    )
    RowAction(
        stringResource(R.string.controller_setup_next),
        mapping.onSkip,
        if (navigating && step != null) Modifier.anchoredBy(focus) else touchOnly,
        enabled = enabled && step != null,
        trailing = { Caret(RIGHT, it) },
    )
}

// Touch only while mapping, reachable by the controller while navigating; focus starts on it once every
// step is done.
@Composable
private fun DoneButton(
    wizard: WizardUiState,
    focus: FocusAnchor,
    mapping: MappingActions,
) {
    val navigating = wizard.paused && !wizard.confirming
    RowAction(
        stringResource(R.string.controller_setup_done),
        mapping.onDone,
        when {
            navigating && wizard.current == null -> Modifier.anchoredBy(focus)
            navigating -> Modifier
            else -> Modifier.focusProperties { canFocus = false }
        },
        enabled = !wizard.loading,
    )
}

/** A small spinner beside "Reading the controller…", for as long as it is. */
@Composable
internal fun Reading(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            color = MaterialTheme.dockColors.textMuted,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.controller_setup_reading_the_controller),
            color = MaterialTheme.dockColors.textMuted,
            fontSize = 13.sp,
        )
    }
}

/**
 * Whether to save what was pressed, over the screen. Cancel, or B, closes it with nothing lost;
 * Discard leaves without saving.
 */
@Composable
internal fun ConfirmWindow(
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
) {
    // Steps, as "6 of 24" counts them: each way of a stick is one.
    val changed = wizard.steps.count { it.role in wizard.wizard.fresh }
    val left = wizard.steps.size - changed
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .padding(18.dp),
        ) {
            Text(
                stringResource(R.string.controller_setup_confirm_title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.controller_setup_confirm_counts, changed.toString(), left.toString()),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RowAction(stringResource(R.string.controller_setup_hint_cancel), actions.mapping.onKeepGoing)
                Spacer(Modifier.width(24.dp))
                RowAction(stringResource(R.string.controller_setup_discard), actions.onCancelMapping, danger = true)
                RowAction(
                    stringResource(R.string.controller_setup_save),
                    actions.mapping.onSave,
                    Modifier.anchoredBy(focus),
                    loading = wizard.saved,
                    filled = true,
                )
            }
        }
    }
}

// A plain bar: Material's version draws a stop dot at the far end that read as a second marker.
@Composable
private fun Bar(
    fraction: Float,
    colour: Color,
    widthDp: Int,
) {
    Box(
        Modifier
            .width(widthDp.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colour))
    }
}

@Composable
private fun stepTitle(step: WizardStep): String {
    // Each stick axis: its positive end (right, down), then its negative end (left, up).
    val (positive, negative) =
        when (step.role) {
            GamepadRole.LEFTX ->
                R.string.controller_setup_push_left_stick_right to
                    R.string.controller_setup_push_left_stick_left
            GamepadRole.LEFTY ->
                R.string.controller_setup_push_left_stick_down to
                    R.string.controller_setup_push_left_stick_up
            GamepadRole.RIGHTX ->
                R.string.controller_setup_push_right_stick_right to
                    R.string.controller_setup_push_right_stick_left
            GamepadRole.RIGHTY ->
                R.string.controller_setup_push_right_stick_down to
                    R.string.controller_setup_push_right_stick_up
            else -> return stringResource(R.string.controller_setup_press_on_controller, roleName(step.role))
        }
    return stringResource(if (step.direction < 0) negative else positive)
}

/**
 * How far through the steps on the left, or while a control is held, which one and how far through the
 * hold; Previous and Next on the right, off until the controller is read and gone when it cannot run or
 * is saving.
 */
@Composable
internal fun MappingFooter(
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val held = wizard.held
        if (held != null) {
            HoldMeter(held, wizard.holdCycle, wizard.holdCycleMs)
        } else if (wizard.blocker == null && wizard.steps.isNotEmpty()) {
            val at = wizard.wizard.index.coerceAtMost(wizard.steps.size - 1) + 1
            FooterText(stringResource(R.string.controller_setup_step_of, at, wizard.steps.size))
            Spacer(Modifier.width(10.dp))
            val progress = (wizard.wizard.index.toFloat() / wizard.steps.size).coerceIn(0f, 1f)
            Bar(progress, MaterialTheme.dockColors.highlight, 180)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (wizard.blocker == null && !wizard.saved) {
                StepButtons(wizard, wizard.current, focus, actions.mapping, enabled = !wizard.loading)
            }
        }
    }
}

private const val LEFT = 270f
private const val RIGHT = 90f
