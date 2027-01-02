package com.odininputmirror.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a number can be. A larger or smaller one is taken as the nearest of these. */
internal class NumberLimits(
    val min: Long = 0,
    val max: Long = Long.MAX_VALUE,
    /** What one press of a button adds or takes, and what it does once held for a while. */
    private val step: Long = 50,
    private val heldStep: Long = step * 5,
) {
    fun step(held: Boolean) = if (held) heldStep else step
}

/**
 * Numbers given to be saved and not yet seen back. Saving takes a moment, in which the stored number is
 * an older one: not what the next number is compared with, and not to be shown.
 * They are forgotten after a while, as two saved close together may be seen back as one.
 */
internal class SentNumbers(
    private val nowMs: () -> Long = SystemClock::uptimeMillis,
) {
    private val sent = mutableListOf<Long>()
    private var lastSentMs = 0L

    fun latest(stored: Long): Long {
        forgetOld()
        return sent.lastOrNull() ?: stored
    }

    fun add(number: Long) {
        sent += number
        lastSentMs = nowMs()
    }

    private fun forgetOld() {
        if (nowMs() - lastSentMs > LONGEST_SAVE_MS) clear()
    }

    fun clear() = sent.clear()

    /** Whether [stored], just read back, is the number now: the last one sent, or one set elsewhere. */
    fun isCurrent(stored: Long): Boolean {
        forgetOld()
        val own = sent.indexOf(stored)
        if (own in 0 until sent.lastIndex) {
            sent.subList(0, own + 1).clear()
            return false
        }
        sent.clear()
        return true
    }
}

/**
 * A number between minus and plus, in one frame. The D-pad stops at all three.
 * A or a touch on the number opens Android's keyboard. The field is a platform EditText, for Retroid's
 * DummyIme, and takes focus only while it is being typed in.
 */
@Composable
internal fun NumberValueRow(
    title: String,
    description: String,
    value: Long,
    disabled: Boolean,
    onChange: (Long) -> Unit,
    // Names the row and its parts for the device tests.
    tag: String,
    modifier: Modifier = Modifier,
    fieldFocus: FocusRequester = remember { FocusRequester() },
    maxDigits: Int = 6,
    // Counts saves that failed, so the field goes back to the number that is stored.
    saveFailures: Int = 0,
    limits: NumberLimits = NumberLimits(),
) {
    var localText by remember { mutableStateOf(value.toString()) }
    var typing by remember { mutableStateOf(false) }
    // A run of presses is saved once, when it ends. Each press restarts the wait, so they are only counted up.
    var presses by remember { mutableIntStateOf(0) }
    var stepped by remember { mutableStateOf(false) }
    val sent = remember { SentNumbers() }
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val editRef = remember { mutableStateOf<NumberEditText?>(null) }
    val valueRef = rememberUpdatedState(value)
    val onChangeRef = rememberUpdatedState(onChange)
    val fieldInteraction = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteraction.collectIsFocusedAsState()

    fun openEditor() {
        if (disabled) return
        val edit = editRef.value ?: return
        edit.isFocusable = true
        edit.isFocusableInTouchMode = true
        edit.requestFocus()
        edit.setSelection(edit.text?.length ?: 0)
        edit.post { context.keyboard?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT) }
    }

    fun commit() {
        stepped = false
        val current = sent.latest(valueRef.value)
        val parsed = localText.toLongOrNull()?.coerceIn(limits.min, limits.max)
        localText = (parsed ?: current).toString()
        if (parsed != null && parsed != current) {
            sent.add(parsed)
            onChangeRef.value(parsed)
        }
    }

    // Losing focus saves what was typed. The ring goes back to the number, where the D-pad left it.
    fun closeEditor() {
        val edit = editRef.value ?: return
        context.keyboard?.hideSoftInputFromWindow(edit.windowToken, 0)
        edit.clearFocus()
        scope.launch {
            withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
        }
    }

    fun change(by: Long) {
        val from = localText.toLongOrNull() ?: valueRef.value
        localText = (from + by).coerceIn(limits.min, limits.max).toString()
        stepped = true
        presses++
    }
    LaunchedEffect(presses) {
        if (!stepped) return@LaunchedEffect
        delay(SAVE_AFTER_MS)
        commit()
    }
    LaunchedEffect(value) {
        if (sent.isCurrent(value) && !typing && !stepped) localText = value.toString()
    }
    LaunchedEffect(saveFailures) {
        sent.clear()
        if (!typing && !stepped) localText = value.toString()
    }

    val gamepad = LocalGamepadBridge.current
    DisposableEffect(gamepad) {
        onDispose {
            // Leaving the pane keeps what was typed or stepped to.
            if (typing || stepped) commit()
            gamepad.suppressFocusAnchor = false
        }
    }

    val marked = typing || fieldFocused
    val padH = with(density) { 4.dp.roundToPx() }
    val radius = with(density) { 6.dp.toPx() }
    val colours =
        FieldColours(
            text =
                if (disabled) {
                    MaterialTheme.dockColors.fieldTextDisabled.toArgb()
                } else {
                    MaterialTheme.colorScheme.onSurface.toArgb()
                },
            hint = MaterialTheme.dockColors.textMuted.toArgb(),
            fill = (if (marked) MaterialTheme.dockColors.focusBg else Color.Transparent).toArgb(),
            border = (if (marked) MaterialTheme.dockColors.focus else Color.Transparent).toArgb(),
            cursor = MaterialTheme.dockColors.fieldCursor.toArgb(),
            selection = MaterialTheme.dockColors.fieldSelection.toArgb(),
        )
    val borderWidth = with(density) { 2.dp.roundToPx() }
    val shown = localText.toLongOrNull() ?: value
    ActionRow(title = title, description = description, modifier = modifier.testTag(tag), enabled = !disabled) {
        val frame = RoundedCornerShape(6.dp)
        Row(
            Modifier
                .clip(frame)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, frame),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepButton(
                icon = Icons.Filled.Remove,
                label = stringResource(R.string.settings_number_lower, title),
                number = localText,
                active = !disabled && shown > limits.min,
                onStep = { held -> change(-limits.step(held)) },
                modifier = Modifier.testTag(TestIds.part(tag, TestIds.LOWER)),
            )
            Box(
                Modifier
                    .testTag(TestIds.part(tag, TestIds.FIELD))
                    .focusRequester(fieldFocus)
                    // A screen reader does not see the platform field, so this says the number and opens it.
                    .semantics {
                        contentDescription = title
                        stateDescription = localText
                        if (disabled) disabled()
                    }.clickable(interactionSource = fieldInteraction, indication = null, onClick = ::openEditor),
            ) {
                AndroidView(
                    factory = { ctx ->
                        NumberEditText(ctx).apply {
                            setText(localText)
                            filters = arrayOf(InputFilter.LengthFilter(maxDigits))
                            background = GradientDrawable().apply { cornerRadius = radius }
                            setPadding(padH, 0, padH, 0)
                            doAfterTextChanged { localText = it?.toString().orEmpty() }
                            setOnFocusChangeListener { _, hasFocus ->
                                typing = hasFocus
                                gamepad.suppressFocusAnchor = hasFocus
                                if (!hasFocus) {
                                    isFocusable = false
                                    commit()
                                }
                            }
                            setOnEditorActionListener { _, action, _ ->
                                (action == EditorInfo.IME_ACTION_DONE).also { if (it) onLeave() }
                            }
                            editRef.value = this
                        }
                    },
                    update = { edit ->
                        edit.isEnabled = !disabled
                        edit.onTouched = ::openEditor
                        edit.onLeave = ::closeEditor
                        edit.paint(colours, borderWidth)
                        if (edit.text.toString() != localText) {
                            edit.setText(localText)
                            edit.setSelection(edit.text.length)
                        }
                    },
                    modifier =
                        Modifier
                            .width(54.dp)
                            .height(30.dp)
                            .focusProperties { canFocus = false },
                )
            }
            StepButton(
                icon = Icons.Filled.Add,
                label = stringResource(R.string.settings_number_raise, title),
                number = localText,
                active = !disabled && shown < limits.max,
                onStep = { held -> change(limits.step(held)) },
                modifier = Modifier.testTag(TestIds.part(tag, TestIds.RAISE)),
            )
        }
    }
}

/** Minus or plus. Held, it repeats; it keeps the D-pad's focus while greyed. */
@Composable
private fun StepButton(
    icon: ImageVector,
    label: String,
    number: String,
    active: Boolean,
    onStep: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val held by interaction.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    val canStep by rememberUpdatedState(active)
    // The release that ends a hold is a click too, and must not add a step.
    val repeated = remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        repeated.value = false
        if (!held) return@LaunchedEffect
        delay(HOLD_AFTER_MS)
        var steps = 0
        while (canStep) {
            repeated.value = true
            step(steps++ >= SMALL_HELD_STEPS)
            delay(REPEAT_MS)
        }
    }
    val colour =
        when {
            !active -> MaterialTheme.dockColors.textMuted.copy(alpha = 0.35f)
            focused -> MaterialTheme.dockColors.focus
            else -> MaterialTheme.colorScheme.onSurface
        }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            modifier
                .size(30.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(
                    width = 2.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else Color.Transparent,
                    shape = shape,
                ).semantics {
                    contentDescription = label
                    // So that a screen reader says the new number after a press.
                    stateDescription = number
                    if (!active) disabled()
                }.clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                    if (active && !repeated.value) onStep(false)
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colour, modifier = Modifier.size(16.dp))
    }
}

/** Takes focus only when opened, so the D-pad never lands in the text, and leaves on Back, Up and Down. */
private class NumberEditText(
    context: Context,
) : EditText(context) {
    var onTouched = {}
    var onLeave = {}

    init {
        inputType = InputType.TYPE_CLASS_NUMBER
        imeOptions = EditorInfo.IME_ACTION_DONE
        isSingleLine = true
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = context.resources.getFont(R.font.inter_medium)
        includeFontPadding = false
        // The platform style sets a ~48dp minimum, taller than a toggle row allows.
        minHeight = 0
        minimumHeight = 0
        isFocusable = false
    }

    // The click is still performed, by super; a screen reader uses the box around the field.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isEnabled && !isFocused && event.action == MotionEvent.ACTION_UP) onTouched()
        return super.onTouchEvent(event)
    }

    override fun onKeyPreIme(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!isFocused || keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(keyCode, event)
        if (event.action == KeyEvent.ACTION_UP) onLeave()
        return true
    }

    // Only what the keyboard did not take for itself arrives here.
    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) {
            return super.onKeyDown(keyCode, event)
        }
        onLeave()
        return true
    }
}

private val Context.keyboard get() = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

private const val LONGEST_SAVE_MS = 5_000L
private const val SAVE_AFTER_MS = 500L
private const val HOLD_AFTER_MS = 400L
private const val REPEAT_MS = 100L
private const val SMALL_HELD_STEPS = 5

internal data class FieldColours(
    val text: Int,
    val hint: Int,
    val fill: Int,
    val border: Int,
    val cursor: Int,
    val selection: Int,
)

/** The platform field keeps the colours it was made with, so a change of theme has to be painted on. */
internal fun EditText.paint(
    colours: FieldColours,
    borderWidth: Int,
) {
    if (tag == colours) return
    tag = colours
    setTextColor(colours.text)
    setHintTextColor(colours.hint)
    highlightColor = colours.selection
    (background as? GradientDrawable)?.run {
        setColor(colours.fill)
        setStroke(borderWidth, colours.border)
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

    fun Drawable.tinted() = mutate().apply { setTint(colours.cursor) }
    textCursorDrawable?.let { setTextCursorDrawable(it.tinted()) }
    textSelectHandle?.let { setTextSelectHandle(it.tinted()) }
    textSelectHandleLeft?.let { setTextSelectHandleLeft(it.tinted()) }
    textSelectHandleRight?.let { setTextSelectHandleRight(it.tinted()) }
}
