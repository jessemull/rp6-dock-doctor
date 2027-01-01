package com.odininputmirror.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors

/**
 * ActionRow-aligned number field: title (+ unit in parens) left, naked EditText right.
 * Platform EditText for Retroid DummyIme, opened by touch or a screen reader. D-pad focuses the card;
 * Select/Enter there changes the number with Left and Right instead, since a controller cannot move
 * around the on-screen keyboard. The EditText stays non-focusable for the D-pad.
 */
@Composable
internal fun NumberValueRow(
    title: String,
    description: String,
    value: Long,
    disabled: Boolean,
    onChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
    maxDigits: Int = 6,
    // Counts saves that failed, so the field goes back to the number that is stored.
    saveFailures: Int = 0,
    // A larger number is taken as this one.
    max: Long = Long.MAX_VALUE,
) {
    var localText by remember { mutableStateOf(value.toString()) }
    var fieldFocused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val editRef = remember { mutableStateOf<EditText?>(null) }
    val valueRef = rememberUpdatedState(value)
    val disabledRef = rememberUpdatedState(disabled)
    val onChangeRef = rememberUpdatedState(onChange)
    val committing = remember { mutableStateOf(false) }
    val rowInteraction = remember { MutableInteractionSource() }
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    val adjustment = remember { NumberAdjustment() }

    fun hideIme(edit: EditText) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(edit.windowToken, 0)
    }

    fun openEditor() {
        if (disabled) return
        val edit = editRef.value ?: return
        edit.isFocusable = true
        edit.isFocusableInTouchMode = true
        edit.requestFocus()
        edit.setSelection(edit.text?.length ?: 0)
        edit.post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun commitFrom(raw: String) {
        val current = valueRef.value
        val parsed = raw.toLongOrNull()?.coerceAtMost(max)
        localText = (parsed ?: current).toString()
        editRef.value?.let { e -> if (e.text.toString() != localText) e.setText(localText) }
        if (parsed != null && parsed != current) onChangeRef.value(parsed)
    }

    fun adjust(change: Adjusted) {
        when (change) {
            is Adjusted.To -> localText = change.number.toString()
            Adjusted.Save -> {
                adjustment.end()
                commitFrom(localText)
            }
            Adjusted.Cancel -> {
                adjustment.end()
                localText = valueRef.value.toString()
            }
        }
    }
    BackHandler(enabled = adjustment.active) { adjust(Adjusted.Cancel) }
    LaunchedEffect(disabled) { if (disabled && adjustment.active) adjust(Adjusted.Cancel) }

    LaunchedEffect(value, saveFailures) {
        if (!fieldFocused && !adjustment.active && localText.toLongOrNull() != value) {
            localText = value.toString()
            editRef.value?.let { edit ->
                if (edit.text.toString() != localText) {
                    edit.setText(localText)
                    edit.setSelection(localText.length)
                }
            }
        }
    }

    val gamepad = LocalGamepadBridge.current
    DisposableEffect(gamepad) {
        onDispose {
            // Leaving the pane while the number is being changed keeps the new one.
            if (fieldFocused || adjustment.active) commitFrom(localText)
            gamepad.suppressFocusAnchor = false
        }
    }

    val grouped = LocalInSettingsGroup.current
    val editing = fieldFocused || adjustment.active
    val borderColor = if (editing) MaterialTheme.dockColors.focus else MaterialTheme.dockColors.borderStrong
    val padH = with(density) { 8.dp.roundToPx() }
    val radius = with(density) { 6.dp.toPx() }
    val fieldColours =
        FieldColours(
            text =
                if (disabled) {
                    MaterialTheme.dockColors.fieldTextDisabled.toArgb()
                } else {
                    MaterialTheme.colorScheme.onSurface.toArgb()
                },
            hint = MaterialTheme.dockColors.textMuted.toArgb(),
            fill = MaterialTheme.colorScheme.surfaceVariant.toArgb(),
            border = borderColor.toArgb(),
            cursor = MaterialTheme.dockColors.fieldCursor.toArgb(),
            selection = MaterialTheme.dockColors.fieldSelection.toArgb(),
        )
    val borderWidth = with(density) { 1.dp.roundToPx() }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .numberRowFrame(highlighted = rowFocused || editing, grouped = grouped)
                // A screen reader does not see the platform field, so the row says the number and opens it.
                .semantics(mergeDescendants = true) {
                    stateDescription = localText
                    if (disabled) {
                        disabled()
                    } else {
                        onClick {
                            openEditor()
                            true
                        }
                    }
                } // Focusable while greyed, like other rows, so the D-pad can walk past it.
                .onFocusChanged { if (!it.isFocused && adjustment.active) adjust(Adjusted.Save) }
                .onPreviewKeyEvent { event ->
                    adjustment.onKey(event, localText.toLongOrNull() ?: value, max, ::adjust)
                }.focusable(interactionSource = rowInteraction)
                .onKeyEvent { event ->
                    if (disabled || event.type != KeyEventType.KeyUp) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            adjustment.start()
                            true
                        }
                        else -> false
                    }
                }.padding(horizontal = 16.dp, vertical = if (grouped) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        NumberRowText(
            title = title,
            description = if (adjustment.active) stringResource(R.string.settings_number_adjust_hint) else description,
            disabled = disabled,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        AndroidView(
            factory = { ctx ->
                EditText(ctx).apply {
                    setText(localText)
                    setSelection(localText.length)
                    inputType = InputType.TYPE_CLASS_NUMBER
                    imeOptions = EditorInfo.IME_ACTION_DONE
                    isSingleLine = true
                    filters = arrayOf(InputFilter.LengthFilter(maxDigits))
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = ctx.resources.getFont(R.font.inter_medium)
                    includeFontPadding = false
                    // The platform EditText style sets a ~48dp minimum, taller than a toggle row allows.
                    minHeight = 0
                    minimumHeight = 0
                    // D-pad must not land here; Select/touch temporarily enables focus via openEditor().
                    isFocusable = false
                    background =
                        GradientDrawable().apply {
                            setShape(GradientDrawable.RECTANGLE)
                            cornerRadius = radius
                        }
                    setPadding(padH, 0, padH, 0)
                    isEnabled = !disabled
                    setOnTouchListener { v, _ ->
                        if (!disabledRef.value) {
                            (v as EditText).isFocusable = true
                            v.isFocusableInTouchMode = true
                            v.requestFocus()
                            v.post {
                                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                            }
                        }
                        false
                    }
                    addTextChangedListener(
                        object : TextWatcher {
                            override fun beforeTextChanged(
                                s: CharSequence?,
                                start: Int,
                                count: Int,
                                after: Int,
                            ) = Unit

                            override fun onTextChanged(
                                s: CharSequence?,
                                start: Int,
                                before: Int,
                                count: Int,
                            ) = Unit

                            override fun afterTextChanged(s: Editable?) {
                                val t = s?.toString().orEmpty()
                                val digits = t.filter { it.isDigit() }.take(maxDigits)
                                if (digits != t) {
                                    s?.replace(0, s.length, digits)
                                    return
                                }
                                localText = t
                            }
                        },
                    )
                    setOnFocusChangeListener { _, hasFocus ->
                        fieldFocused = hasFocus
                        gamepad.suppressFocusAnchor = hasFocus
                        if (hasFocus) {
                            committing.value = false
                        } else {
                            isFocusable = false
                            if (!committing.value) {
                                commitFrom(text.toString())
                            } else {
                                committing.value = false
                            }
                        }
                    }
                    setOnEditorActionListener { v, actionId, _ ->
                        if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                        if (committing.value || !v.isFocused) {
                            hideIme(this)
                            return@setOnEditorActionListener true
                        }
                        committing.value = true
                        commitFrom(text.toString())
                        hideIme(this)
                        clearFocus()
                        true
                    }
                    editRef.value = this
                }
            },
            update = { edit ->
                edit.isEnabled = !disabled
                // Never strip focusability while the field is active — that kills IME mid-type.
                if (!edit.isFocused) edit.isFocusable = false
                edit.paint(fieldColours, borderWidth)
                if (!edit.isFocused && edit.text.toString() != localText) {
                    edit.setText(localText)
                    edit.setSelection(localText.length)
                }
            },
            modifier =
                Modifier
                    .width(72.dp)
                    .height(30.dp)
                    .focusProperties { canFocus = false },
        )
    }
}

@Composable
private fun NumberRowText(
    title: String,
    description: String,
    disabled: Boolean,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        Text(
            title,
            color = if (disabled) MaterialTheme.dockColors.textMuted else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(RowTextGap))
        Text(
            description,
            color =
                if (disabled) {
                    MaterialTheme.dockColors.textMuted
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            fontSize = 13.sp,
            lineHeight = 16.sp,
        )
    }
}

/** The row's outline and fill, as every settings row has them. */
@Composable
private fun Modifier.numberRowFrame(
    highlighted: Boolean,
    grouped: Boolean,
): Modifier {
    val shape = RoundedCornerShape(6.dp)
    val idleBackground = if (grouped) Color.Transparent else MaterialTheme.colorScheme.surface
    val idleBorder = if (grouped) Color.Transparent else MaterialTheme.colorScheme.outline
    return heightIn(min = if (grouped) 48.dp else 74.dp)
        .clip(shape)
        .background(if (highlighted) MaterialTheme.dockColors.focusBg else idleBackground)
        .border(
            width = if (highlighted) 2.dp else 1.dp,
            color = if (highlighted) MaterialTheme.dockColors.focus else idleBorder,
            shape = shape,
        )
}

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
