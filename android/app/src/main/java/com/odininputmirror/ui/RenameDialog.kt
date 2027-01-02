package com.odininputmirror.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import com.odininputmirror.R
import com.odininputmirror.data.PadNames
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay

/**
 * Asks what to call a controller. The buttons work from a controller; the name is typed by touch, as the
 * D-pad closes the on-screen keyboard instead of moving around it.
 */
@Composable
internal fun RenameDialog(
    target: RenameTarget,
    /** The name typed, or empty for the controller's own. */
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Null until the name is edited, so Save on an untouched one changes nothing.
    var typed by rememberSaveable(target) { mutableStateOf<String?>(null) }
    val save = {
        typed?.let(onRename)
        onDismiss()
    }
    // On Cancel, as the first button throws a name away.
    val first = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The dialog's window takes focus a few frames after it opens; keep asking until it sticks.
        repeat(WINDOW_FOCUS_ATTEMPTS) {
            if (firstFocused) return@LaunchedEffect
            // requestFocus throws while the node is not attached; the D-pad still reaches it.
            runCatching { first.requestFocus() }
            delay(WINDOW_FOCUS_RETRY_MS)
        }
    }
    SettingsDialog(
        title = stringResource(R.string.controller_rename_title),
        onDismiss = onDismiss,
        tag = TestIds.DIALOG_RENAME,
        content = {
            NameField(
                name = typed ?: target.name,
                hint = target.original,
                onChange = { typed = it },
                onDone = save,
            )
        },
    ) {
        RowAction(
            stringResource(R.string.settings_reset),
            onClick = {
                onRename("")
                onDismiss()
            },
            enabled = target.name != target.original,
            modifier = Modifier.testTag(TestIds.DIALOG_ORIGINAL_NAME),
        )
        // The odd one out goes on the left, as in setup.
        Spacer(Modifier.weight(1f))
        SettingsButton(
            stringResource(R.string.settings_cancel),
            ButtonKind.Plain,
            onClick = onDismiss,
            modifier =
                Modifier
                    .focusRequester(first)
                    .onFocusChanged { firstFocused = it.isFocused }
                    .testTag(TestIds.DIALOG_CANCEL),
        )
        SettingsButton(
            stringResource(R.string.settings_save),
            ButtonKind.Primary,
            onClick = save,
            modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
        )
    }
}

/** A platform field, as [NumberValueRow] has, which the D-pad passes over. */
@Composable
private fun NameField(
    name: String,
    hint: String,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val density = LocalDensity.current
    val changed by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val label = stringResource(R.string.controller_rename_field)
    var focused by remember { mutableStateOf(false) }
    val colours =
        FieldColours(
            text = MaterialTheme.colorScheme.onSurface.toArgb(),
            hint = MaterialTheme.dockColors.textMuted.toArgb(),
            fill = MaterialTheme.colorScheme.surfaceVariant.toArgb(),
            border = (if (focused) MaterialTheme.dockColors.focus else MaterialTheme.dockColors.borderStrong).toArgb(),
            cursor = MaterialTheme.dockColors.fieldCursor.toArgb(),
            selection = MaterialTheme.dockColors.fieldSelection.toArgb(),
        )
    AndroidView(
        factory = { context ->
            EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                // In landscape the keyboard would otherwise cover the whole screen with its own field.
                imeOptions =
                    EditorInfo.IME_ACTION_DONE or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                    EditorInfo.IME_FLAG_NO_FULLSCREEN
                isSingleLine = true
                filters = arrayOf(InputFilter.LengthFilter(PadNames.MAX_LENGTH))
                setText(name)
                this.hint = hint
                contentDescription = label
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = context.resources.getFont(R.font.inter_medium)
                includeFontPadding = false
                minHeight = 0
                minimumHeight = 0
                background = GradientDrawable().apply { cornerRadius = with(density) { 6.dp.toPx() } }
                with(density) { setPadding(12.dp.roundToPx(), 0, 12.dp.roundToPx(), 0) }
                // Out of the D-pad's way until it is touched, or opened by a screen reader.
                isFocusable = false
                setOnClickListener { openKeyboard() }
                setOnFocusChangeListener { _, hasFocus ->
                    focused = hasFocus
                    if (!hasFocus) isFocusable = false
                }
                doAfterTextChanged { changed(it?.toString().orEmpty()) }
                setOnEditorActionListener { _, action, _ ->
                    (action == EditorInfo.IME_ACTION_DONE).also { if (it) done() }
                }
            }
        },
        update = { it.paint(colours, with(density) { 1.dp.roundToPx() }) },
        modifier =
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .focusProperties { canFocus = false },
    )
}

private fun EditText.openKeyboard() {
    if (!isFocused) {
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        setSelection(text.length)
    }
    post {
        val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        keyboard?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
}
