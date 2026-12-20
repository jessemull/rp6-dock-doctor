package com.odininputmirror.ui

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onAutoMirror: (Boolean) -> Unit,
    onTvPadMode: (Boolean) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val preferTv =
        when (mirror.manualModeOverride ?: mirror.padMode) {
            PadMode.TvPad, PadMode.Pending -> true
            PadMode.Handheld -> false
            null -> mirror.docked
        }

    val displayItem =
        if (mirror.docked) {
            StatusItem("Display", "Docked", StatusTone.Good)
        } else {
            StatusItem("Display", "Undocked", StatusTone.Off)
        }
    val mirrorItem =
        when {
            !dockPad.masterEnabled -> StatusItem("Forwarding", "Off", StatusTone.Off)
            mirror.enabled -> StatusItem("Forwarding", "On", StatusTone.Good)
            mirror.restartWaiting -> StatusItem("Forwarding", "Starting…", StatusTone.Wait)
            !mirror.autoMirrorEnabled -> StatusItem("Forwarding", "Off", StatusTone.Off)
            mirror.loading -> StatusItem("Forwarding", "Scanning…", StatusTone.Wait)
            else -> StatusItem("Forwarding", "Standby", StatusTone.Wait)
        }
    val externalPresent = !mirror.externalDevice?.path.isNullOrBlank()
    val padsItem =
        when {
            mirror.enabled -> StatusItem("Controllers", "Ready", StatusTone.Good)
            mirror.localDevice == null -> StatusItem("Controllers", "Need Built-In", StatusTone.Wait)
            !externalPresent -> StatusItem("Controllers", "Need External", StatusTone.Wait)
            mirror.restartWaiting -> StatusItem("Controllers", "Starting…", StatusTone.Wait)
            else -> StatusItem("Controllers", "Ready", StatusTone.Good)
        }
    val statusHint =
        when {
            mirror.loading -> "Scanning for controllers…"
            !dockPad.masterEnabled -> "Turn on RP6 Dock Doctor to run."
            mirror.enabled -> null
            mirror.restartWaiting -> "Forwarding will start automatically."
            mirror.localDevice == null -> "Connect or wake the built-in controller."
            !externalPresent -> "Assign or connect an external controller."
            !mirror.autoMirrorEnabled -> "Turn on automatic forwarding to start when docked."
            !mirror.docked -> "Dock to an external display when you are ready."
            else -> null
        }

    PaneColumn {
        SectionHeader("Setup", "First-run walkthrough for docking, notifications, and controllers.")
        ActionRow(
            title = "RP6 Dock Doctor Setup",
            description = "Re-open the guided setup anytime.",
        ) {
            RowAction("Setup", onClick = onOpenSetup, accent = true)
        }
        SectionHeader("Dock Status", statusHint)
        DockStatusCard(items = listOf(displayItem, mirrorItem, padsItem))
        SectionHeader("Dock Options", "Core controls for docked play.")
        SettingRow(
            title = "Enable RP6 Dock Doctor",
            description = "Toggle RP6 Dock Doctor on and off.",
            checked = dockPad.masterEnabled,
            enabled = !mirror.busy,
            onCheckedChange = onMaster,
        )
        SettingRow(
            title = "Automatic Forwarding",
            description = "When docked, forward the assigned controller to the built-in pad.",
            checked = mirror.autoMirrorEnabled,
            enabled = !mirror.busy && dockPad.masterEnabled,
            onCheckedChange = onAutoMirror,
        )
        SettingRow(
            title = "TV Controller Mode",
            description = "On uses the TV layout when docked. Off keeps handheld.",
            checked = preferTv,
            enabled = dockPad.masterEnabled && !mirror.busy,
            onCheckedChange = { wantTv ->
                if (wantTv != preferTv) onTvPadMode(wantTv)
            },
        )
    }
}

@Composable
internal fun GesturesPane(
    mirror: MirrorUiState,
    onHomeAsBack: (Boolean) -> Unit,
    onComboKill: (Boolean) -> Unit,
    onVirtualMouse: (Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader("Gestures", "Shortcuts on the forwarded controller while forwarding is running.")
        SettingRow(
            title = "Home As Back",
            description = "External home is used as a back button.",
            checked = mirror.homeAsBack,
            enabled = !mirror.busy,
            onCheckedChange = onHomeAsBack,
        )
        SettingRow(
            title = "Select + Start Exit",
            description = "Hold select and start for 3 seconds to close an app.",
            checked = mirror.comboHoldKillApp,
            enabled = !mirror.busy,
            onCheckedChange = onComboKill,
        )
        SettingRow(
            title = "Virtual Mouse",
            description = "Select + R3 toggles cursor mode. Use the joystick to navigate and A/B to click.",
            checked = mirror.virtualMouse,
            enabled = !mirror.busy,
            onCheckedChange = onVirtualMouse,
        )
    }
}

@Composable
internal fun ExtrasPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader("Extras", "Changes while docked, restored when you undock.")
        SettingRow(
            title = "Enable Extras",
            description = "Off ignores every option below.",
            checked = dockPad.systemExtrasEnabled,
            enabled = dockPad.masterEnabled && !busy,
            onCheckedChange = onSystemExtrasMaster,
        )
        dockPad.systemExtras.forEach { extra ->
            val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
            // Prefer which extras are selected anytime; Enable Extras only gates applying them.
            SettingRow(
                title = title,
                description = description,
                checked = extra.id in dockPad.enabledSystemExtraIds,
                enabled = dockPad.masterEnabled && !busy,
                onCheckedChange = { onToggleSystemExtra(extra.id, it) },
            )
        }
    }
}

private fun extrasCopy(
    id: String,
    fallbackLabel: String,
    fallbackDescription: String,
): Pair<String, String> =
    when (id) {
        "gamepad_takeover" ->
            "Gamepad Takeover" to "Use external controllers on TV instead of the built-in controls."
        "tv_landscape" ->
            "Landscape Mode" to "Enabled when docked, restored when undocked."
        "handheld_screen_dim" ->
            "Dim Screen" to "Shorter timeout on the pocket screen while docked."
        "fan_performance" ->
            "Performance Fan Mode" to "Increase fan speed while docked."
        else -> fallbackLabel to fallbackDescription.let { if (it.endsWith(".")) it else "$it." }
    }

@Composable
internal fun EmulatorsPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
    onConnectDebounce: (Long) -> Unit,
    onDisconnectDebounce: (Long) -> Unit,
) {
    PaneColumn {
        SectionHeader(
            "Emulators",
            "Restart chosen emulators when you dock or undock so they pick up the new controller layout. On force-stops the app. Off leaves it alone.",
        )
        if (dockPad.installedEmulators.isEmpty()) {
            QuietStatus("No known emulators installed.")
        } else {
            dockPad.installedEmulators.forEach { emu ->
                SettingRow(
                    title = emu.displayName,
                    description = emu.platforms,
                    checked = emu.packageName in dockPad.hookPackageNames,
                    enabled = dockPad.masterEnabled && !busy,
                    onCheckedChange = { onToggleEmulatorHook(emu.packageName, it) },
                )
            }
        }
        SectionHeader("Timing", "Wait after the display connects or disconnects before restarting emulators.")
        NumberValueRow(
            title = "On Connect (ms)",
            description = "Delay after the display connects.",
            value = dockPad.connectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onConnectDebounce,
        )
        NumberValueRow(
            title = "On Disconnect (ms)",
            description = "Delay after the display disconnects.",
            value = dockPad.disconnectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onDisconnectDebounce,
        )
    }
}

/**
 * ActionRow-aligned number field: title (+ unit in parens) left, naked EditText right.
 * Platform EditText for Retroid DummyIme. D-pad focuses the card; Select/Enter opens the field + IME.
 * EditText stays non-focusable for D-pad until activated so Left/Right never walk the caret.
 */
@Composable
private fun NumberValueRow(
    title: String,
    description: String,
    value: Long,
    disabled: Boolean,
    onChange: (Long) -> Unit,
    maxDigits: Int = 6,
    maxValue: Long? = null,
) {
    var localText by remember { mutableStateOf(value.toString()) }
    var fieldFocused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val editRef = remember { mutableStateOf<EditText?>(null) }
    val valueRef = rememberUpdatedState(value)
    val onChangeRef = rememberUpdatedState(onChange)
    val committing = remember { mutableStateOf(false) }
    val rowInteraction = remember { MutableInteractionSource() }
    val rowFocused by rowInteraction.collectIsFocusedAsState()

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

    fun commitFrom(
        raw: String,
        reason: String,
    ): Boolean {
        val current = valueRef.value
        var parsed = raw.toLongOrNull()
        if (parsed == null) {
            localText = current.toString()
            editRef.value?.let { e -> if (e.text.toString() != localText) e.setText(localText) }
            return false
        }
        if (maxValue != null) parsed = parsed.coerceIn(0L, maxValue)
        if (parsed == current) {
            localText = parsed.toString()
            return false
        }
        localText = parsed.toString()
        onChangeRef.value(parsed)
        return true
    }

    LaunchedEffect(value) {
        if (!fieldFocused && localText.toLongOrNull() != value) {
            localText = value.toString()
            editRef.value?.let { edit ->
                if (edit.text.toString() != localText) {
                    edit.setText(localText)
                    edit.setSelection(localText.length)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            context.findMainActivity()?.let { activity ->
                if (activity.suppressFocusAnchor) activity.suppressFocusAnchor = false
            }
        }
    }

    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (fieldFocused) Palette.accent else Palette.borderStrong
    val padH = with(density) { 8.dp.roundToPx() }
    val padV = with(density) { 6.dp.roundToPx() }
    val radius = with(density) { 6.dp.toPx() }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .clip(shape)
                .background(if (rowFocused || fieldFocused) Palette.focusBg else Palette.surface)
                .border(
                    width = if (rowFocused || fieldFocused) 2.dp else 1.dp,
                    color = if (rowFocused || fieldFocused) Palette.focus else Palette.border,
                    shape = shape,
                ).focusable(enabled = !disabled, interactionSource = rowInteraction)
                .onKeyEvent { event ->
                    if (disabled || event.type != KeyEventType.KeyUp) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            openEditor()
                            true
                        }
                        else -> false
                    }
                }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = if (disabled) Palette.textMuted else Palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                color = if (disabled) Palette.textMuted else Palette.textSecondary,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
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
                    setTextColor(Palette.textPrimary.toArgb())
                    setHintTextColor(Palette.textMuted.toArgb())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    // D-pad must not land here; Select/touch temporarily enables focus via openEditor().
                    isFocusable = false
                    isFocusableInTouchMode = true
                    background =
                        GradientDrawable().apply {
                            setShape(GradientDrawable.RECTANGLE)
                            cornerRadius = radius
                            setColor(Palette.surfaceRaised.toArgb())
                            setStroke(with(density) { 1.dp.roundToPx() }, borderColor.toArgb())
                        }
                    setPadding(padH, padV, padH, padV)
                    isEnabled = !disabled
                    setOnTouchListener { v, _ ->
                        if (!disabled) {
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
                        context.findMainActivity()?.suppressFocusAnchor = hasFocus
                        if (hasFocus) {
                            committing.value = false
                        } else {
                            isFocusable = false
                            if (!committing.value) {
                                commitFrom(text.toString(), "focusLost")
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
                        commitFrom(text.toString(), "imeDone")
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
                if (!edit.isFocused) {
                    edit.isFocusable = false
                    edit.isFocusableInTouchMode = true
                }
                val bg = edit.background
                if (bg is GradientDrawable) {
                    bg.setStroke(with(density) { 1.dp.roundToPx() }, borderColor.toArgb())
                }
                if (!edit.isFocused && edit.text.toString() != localText) {
                    edit.setText(localText)
                    edit.setSelection(localText.length)
                }
            },
            modifier =
                Modifier
                    .width(72.dp)
                    .focusProperties { canFocus = false },
        )
    }
}

@Composable
internal fun SettingsPane(
    mirror: MirrorUiState,
    settingsViewModel: SettingsViewModel,
    onOpenMapping: () -> Unit,
    onOpenBuiltInPicker: () -> Unit,
) {
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    val dockPad = state.dockPad
    val context = LocalContext.current

    var notifications by remember { mutableStateOf<AppNotificationState?>(null) }
    var notificationRead by remember { mutableIntStateOf(0) }
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { notificationRead++ }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) notificationRead++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notificationRead) {
        notifications = withContext(Dispatchers.IO) { readAppNotificationState(context) }
    }

    var helpAction by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    // Toast once per result — same pattern as MainActivity / supervisor; no notification permission.
    LaunchedEffect(state.result) {
        val result = state.result ?: return@LaunchedEffect
        Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(state.working) {
        if (!state.working) helpAction = null
    }

    val canMap = mirror.externalDevice?.mappingKey != null
    val canPickBuiltIn = !mirror.busy && !mirror.autoMirrorEnabled
    val rumblePrefOn = dockPad.rumbleEnabled
    val canTestRumble = dockPad.masterEnabled && rumblePrefOn && mirror.enabled
    val notifAllowed = notifications == AppNotificationState.Allowed

    PaneColumn {
        SectionHeader("Controls", "Mapping and built-in controller detection.")
        ActionRow(
            title = "Map Controls",
            description =
                if (canMap) {
                    "Change button mapping for the assigned controller."
                } else {
                    "Please assign a controller first using the Controllers tab."
                },
        ) {
            RowAction("Set Up", onClick = onOpenMapping, enabled = canMap, accent = true)
        }
        ActionRow(
            title = "Built-In Controller",
            description =
                if (mirror.autoMirrorEnabled) {
                    "Turn off automatic forwarding on the dock tab first."
                } else {
                    "Choose this handheld's default controller if the wrong one was detected."
                },
        ) {
            RowAction("Choose", onClick = onOpenBuiltInPicker, enabled = canPickBuiltIn)
        }

        SectionHeader("Rumble", "Vibration while the assigned controller is forwarded.")
        SettingRow(
            title = "Forward Rumble",
            description = "Send vibration to the external controller while forwarding.",
            checked = dockPad.rumbleEnabled,
            enabled = dockPad.masterEnabled,
            onCheckedChange = settingsViewModel::setRumbleEnabled,
        )
        NumberValueRow(
            title = "Strength (%)",
            description = "How hard the pulse is.",
            value = dockPad.rumbleStrength.toLong(),
            disabled = !dockPad.masterEnabled,
            onChange = { settingsViewModel.setRumbleStrength(it.toInt().coerceIn(0, 100)) },
            maxDigits = 3,
            maxValue = 100L,
        )
        ActionRow(
            title = "Test Rumble",
            description =
                if (canTestRumble) {
                    "Send a short pulse to the source controller."
                } else if (!rumblePrefOn) {
                    "Turn on forward rumble first."
                } else if (!mirror.enabled) {
                    "Works while forwarding is running."
                } else {
                    "Turn on RP6 Dock Doctor first."
                },
        ) {
            RowAction("Test", onClick = { settingsViewModel.testRumble() }, enabled = canTestRumble, accent = true)
        }

        SectionHeader("Notifications", "Keeps the supervisor alive in the background.")
        SettingRow(
            title = "Status Notification",
            description = "Allow the status notification, or change it in system settings.",
            checked = notifAllowed,
            enabled = notifications != null,
            onCheckedChange = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    if (!openAppNotificationSettings(context, "SettingsPane")) {
                        settingsViewModel.noteFailure(
                            "Could not open notification settings. Open the system settings app and allow notifications for RP6 Dock Doctor.",
                        )
                    }
                }
            },
        )

        SectionHeader("Help", "Export logs if something breaks.")
        ActionRow(
            title = "Share Diagnostics",
            description = "Package a report to attach when you ask for help.",
        ) {
            RowAction(
                "Share",
                onClick = {
                    helpAction = "share"
                    settingsViewModel.prepareShare { uri -> shareSettingsReport(context, uri) }
                },
                accent = true,
                enabled = !state.working,
                loading = state.working && helpAction == "share",
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ActionRow(
                title = "Save Diagnostics",
                description = "Save the report under downloads.",
            ) {
                RowAction(
                    "Save",
                    onClick = {
                        helpAction = "save"
                        settingsViewModel.saveToDownloads()
                    },
                    enabled = !state.working,
                    loading = state.working && helpAction == "save",
                )
            }
        }
        ActionRow(
            title = "Clear Logs",
            description = "Empty the log before reproducing a bug.",
        ) {
            RowAction(
                "Clear",
                onClick = {
                    helpAction = "clear"
                    settingsViewModel.clearLogs()
                },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "clear",
            )
        }

        SectionHeader("Maintenance", "Undo system changes, or return to first-run defaults.")
        ActionRow(
            title = "Restore Stock",
            description = "Turn off and undo every system change. Do this before uninstalling.",
        ) {
            RowAction(
                "Restore",
                onClick = { confirmRestore = true },
                enabled = !state.working,
                loading = state.working && helpAction == "restore",
            )
        }
        ActionRow(
            title = "Reset RP6 Dock Doctor",
            description =
                "Restore stock, then clear settings, controller slots, mappings, and the Bluetooth pad list. " +
                    "Forwarding stays off.",
        ) {
            RowAction(
                "Reset",
                onClick = { confirmReset = true },
                danger = true,
                enabled = !state.working,
                loading = state.working && helpAction == "reset",
            )
        }
    }

    if (confirmRestore) {
        SettingsDialog(
            title = "Restore stock?",
            body =
                "This turns RP6 Dock Doctor off, stops forwarding, brings back hidden controllers, " +
                    "and writes back dock extras. Your settings stay. Turn it back on from the dock tab.",
            onDismiss = { if (!state.working) confirmRestore = false },
        ) {
            SettingsButton("Cancel", Palette.surface, onClick = { confirmRestore = false })
            SettingsButton(
                "Restore",
                Palette.dangerSoft,
                onClick = {
                    helpAction = "restore"
                    confirmRestore = false
                    settingsViewModel.restoreStock()
                },
            )
        }
    }

    state.restoreReport?.let { report ->
        SettingsDialog(
            title = if (report.ok) "Stock restored" else "Restore stock did not finish",
            body =
                report.steps.joinToString("\n") { step ->
                    "${if (step.ok) "Done" else "Failed"} · ${step.name}: ${step.detail}"
                } + if (report.ok) "" else "\n\nRun it again, or see Recovery in Help for manual steps.",
            onDismiss = settingsViewModel::dismissRestoreReport,
        ) {
            SettingsButton("Done", Palette.surface, onClick = settingsViewModel::dismissRestoreReport)
        }
    }

    if (confirmReset) {
        SettingsDialog(
            title = "Reset RP6 Dock Doctor?",
            body =
                "This restores stock, then restores defaults and clears controller slots and mappings. " +
                    "Forwarding stays off until you turn on Enable RP6 Dock Doctor in Dock.",
            onDismiss = { if (!state.working) confirmReset = false },
        ) {
            SettingsButton("Cancel", Palette.surface, onClick = { confirmReset = false })
            SettingsButton(
                "Reset",
                Palette.dangerSoft,
                onClick = {
                    helpAction = "reset"
                    settingsViewModel.resetProduct { confirmReset = false }
                },
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.surface)
                    .border(1.dp, Palette.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                title,
                color = Palette.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                color = Palette.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                content = buttons,
            )
        }
    }
}

private fun shareSettingsReport(
    context: Context,
    uri: Uri,
): Boolean {
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "RP6 Dock Doctor diagnostics")
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    return runCatching { context.startActivity(Intent.createChooser(send, "Share Diagnostics")) }
        .onFailure { AppLog.w(SETTINGS_PANE_TAG, "Could not open the share sheet", it) }
        .isSuccess
}

private const val SETTINGS_PANE_TAG = "SettingsPane"
