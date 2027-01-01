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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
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
import com.odininputmirror.ui.TestIds
import com.odininputmirror.ui.theme.dockColors
import kotlin.math.roundToInt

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
 * Press to Map's header: what to press and the line under it, with Previous and Next on the right.
 * Mapping and navigating share it. Close and Done sit in the footer.
 */
@Composable
internal fun MappingHeader(
    wizard: WizardUiState,
    focus: FocusAnchor,
    mapping: MappingActions,
    /** Said in place of the line under the title while the controller is disconnected. */
    lostPad: String? = null,
) {
    val blocker = wizard.blocker
    val steps: @Composable () -> Unit = {
        Row(Modifier.asTitleLine(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButtons(wizard, wizard.current, focus, mapping, enabled = !wizard.loading)
        }
    }
    when {
        blocker != null -> Header(title = blocker.label(), subtitle = null)
        wizard.saved -> Header(title = stringResource(R.string.controller_setup_saving), subtitle = null)
        wizard.loading -> {
            Header(title = stringResource(R.string.controller_setup_map_all), subtitle = null, trailing = steps)
            // Where the steps have their hint, so the drawing below stays put when they arrive.
            Reading(Modifier.padding(top = 2.dp))
        }
        else -> StepHeader(wizard, wizard.current, steps, lostPad)
    }
}

@Composable
private fun StepHeader(
    wizard: WizardUiState,
    step: WizardStep?,
    trailing: @Composable () -> Unit,
    lostPad: String?,
) {
    val navigating = wizard.paused && !wizard.confirming
    val stepTag =
        step?.let { Modifier.testTag(TestIds.mappingStep(it.role.name, it.direction)) } ?: Modifier
    Header(
        modifier = stepTag,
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
    val interrupted = stringResource(R.string.controller_setup_interrupted).takeIf { wizard.interrupted }
    val notice = lostPad ?: interrupted ?: wizard.wizard.notice
    val hint =
        stringResource(
            if (navigating) R.string.controller_setup_navigating_hint else R.string.controller_setup_mapping_hint,
        )
    Text(
        notice ?: hint,
        modifier = Modifier.padding(top = 2.dp),
        color = if (notice != null) MaterialTheme.colorScheme.error else MaterialTheme.dockColors.textMuted,
        fontSize = 13.sp,
        lineHeight = SUBTITLE_LINE,
        maxLines = 1,
    )
}

// The held control's mark and its bar, filled here frame by frame: the controller is only read every
// few frames. Each hold of the gesture refills it.
@Composable
private fun HoldMeter(
    held: CaptureResult,
    action: HoldAction,
    cycle: Int,
    cycleMs: Long,
) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        // Where the hold leads, not the button being held: the user knows which one that is.
        Text(
            stringResource(
                when (action) {
                    HoldAction.PREVIOUS -> R.string.controller_setup_previous
                    HoldAction.NEXT -> R.string.controller_setup_next
                    HoldAction.NAVIGATE -> R.string.controller_setup_navigate
                },
            ),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
        )
        Spacer(Modifier.width(10.dp))
        val fill = remember { Animatable(0f) }
        LaunchedEffect(held, cycle) {
            fill.snapTo(0f)
            fill.animateTo(1f, tween(cycleMs.toInt().coerceAtLeast(1), easing = LinearEasing))
        }
        Bar(MaterialTheme.dockColors.focus, 120) { fill.value }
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
        touchOnly.testTag(TestIds.SETUP_PREVIOUS),
        enabled = enabled && wizard.wizard.index > 0,
        leading = { Caret(LEFT, it) },
    )
    RowAction(
        stringResource(R.string.controller_setup_next),
        mapping.onSkip,
        (if (navigating && step != null) Modifier.anchoredBy(focus) else touchOnly).testTag(TestIds.SETUP_NEXT),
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
    requester: FocusRequester,
) {
    val navigating = wizard.paused && !wizard.confirming
    RowAction(
        stringResource(R.string.controller_setup_done),
        mapping.onDone,
        // Where Down from a column's bottom tile goes.
        Modifier.testTag(TestIds.SETUP_DONE).focusRequester(requester) then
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
            lineHeight = SUBTITLE_LINE,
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
    val changed = wizard.steps.indices.count { it in wizard.wizard.stepPresses }
    val left = wizard.steps.size - changed
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .blocksTouches(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .testTag(TestIds.DIALOG_SAVE_MAPPING)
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
                RowAction(
                    stringResource(R.string.controller_setup_hint_cancel),
                    actions.mapping.onKeepGoing,
                    Modifier.testTag(TestIds.DIALOG_CANCEL),
                    enabled = !wizard.saving,
                )
                Spacer(Modifier.width(24.dp))
                RowAction(
                    stringResource(R.string.controller_setup_discard),
                    actions.onCancelMapping,
                    Modifier.testTag(TestIds.DIALOG_DISCARD),
                    enabled = !wizard.saving,
                    danger = true,
                )
                RowAction(
                    stringResource(R.string.controller_setup_save),
                    actions.mapping.onSave,
                    Modifier.anchoredBy(focus).testTag(TestIds.DIALOG_CONFIRM),
                    loading = wizard.saving,
                    filled = true,
                )
            }
        }
    }
}

internal const val RESET_CONFIRM_TAG = "reset:confirm"

/** Ask before Reset wipes this pad's Press to Map profile and remaps. */
@Composable
internal fun ResetConfirmWindow(
    focus: FocusAnchor,
    onCancel: () -> Unit,
    onReset: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .blocksTouches(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .padding(18.dp),
        ) {
            Text(
                stringResource(R.string.controller_setup_reset_confirm_title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.controller_setup_reset_confirm_body),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                RowAction(stringResource(R.string.controller_setup_hint_cancel), onCancel)
                RowAction(
                    stringResource(R.string.controller_setup_reset),
                    onReset,
                    Modifier
                        .anchoredBy(focus)
                        .testTag(RESET_CONFIRM_TAG),
                    danger = true,
                )
            }
        }
    }
}

// A plain bar: Material's version draws a stop dot at the far end that read as a second marker. The
// fraction is read only while drawing, so a bar that fills on every frame redraws and nothing more.
@Composable
internal fun Bar(
    colour: Color,
    widthDp: Int,
    fraction: () -> Float,
) {
    Box(
        Modifier
            .width(widthDp.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .drawBehind {
                // A whole number of pixels, or the end of the fill is a faded column.
                drawRect(colour, size = Size((size.width * fraction()).roundToInt().toFloat(), size.height))
            },
    )
}

@Composable
private fun stepTitle(step: WizardStep): String =
    if (step.role.isStick || step.role == GamepadRole.LEFTSTICK || step.role == GamepadRole.RIGHTSTICK) {
        choiceName(RoleTarget(step.role, step.direction))
    } else {
        stringResource(R.string.controller_setup_press_on_controller, roleName(step.role))
    }

/**
 * How far through the steps on the left, or while a control is held, which one and how far through the
 * hold; Done on the right, or Close when mapping cannot run. Gone while saving.
 */
@Composable
internal fun MappingFooter(
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
    doneButton: FocusRequester,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val held = wizard.held
        if (held != null) {
            HoldMeter(held, wizard.holdAction, wizard.holdCycle, wizard.holdCycleMs)
        } else if (wizard.blocker == null && wizard.steps.isNotEmpty()) {
            val at = wizard.wizard.index.coerceAtMost(wizard.steps.size - 1) + 1
            FooterText(stringResource(R.string.controller_setup_step_of, at, wizard.steps.size))
            Spacer(Modifier.width(10.dp))
            val progress = (wizard.wizard.index.toFloat() / wizard.steps.size).coerceIn(0f, 1f)
            Bar(MaterialTheme.dockColors.highlight, 180) { progress }
        }
        Spacer(Modifier.weight(1f))
        when {
            wizard.saved -> Unit
            wizard.blocker != null ->
                RowAction(
                    stringResource(R.string.controller_setup_close),
                    actions.onCancelMapping,
                    Modifier.anchoredBy(focus).testTag(TestIds.SETUP_CLOSE),
                )
            else -> DoneButton(wizard, focus, actions.mapping, doneButton)
        }
    }
}

private const val LEFT = 270f
private const val RIGHT = 90f
