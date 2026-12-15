package com.odininputmirror.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.BuildConfig
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.data.AppLog
import com.odininputmirror.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onAutoMirror: (Boolean) -> Unit,
    onToggleMode: () -> Unit,
) {
    PaneColumn {
        SectionHeader("Dock", "Always-needed controls for docked play.")
        QuietStatus(
            buildString {
                append(if (mirror.docked) "Docked" else "Undocked")
                append(" · ")
                append(if (mirror.enabled) "Mirror on" else "Mirror off")
                mirror.padMode?.let { append(" · Mode: $it") }
                if (!dockPad.masterEnabled) append(" · master off")
            },
        )
        SettingRow(
            title = "Master enable",
            description = "Off stands the supervisor down completely.",
            checked = dockPad.masterEnabled,
            enabled = !mirror.busy,
            onCheckedChange = onMaster,
        )
        SettingRow(
            title = "Automatic mirror",
            description = "Start mirroring when docked and assigned pads are present.",
            checked = mirror.autoMirrorEnabled,
            enabled = !mirror.busy && dockPad.masterEnabled,
            onCheckedChange = onAutoMirror,
        )
        SectionHeader("Mode", "TV pad while docked; Handheld undocked.")
        val isTv = when (mirror.padMode) {
            "TvPad", "Pending" -> true
            "Handheld" -> false
            else -> mirror.docked
        }
        SegmentedTwo(
            leftLabel = "TV pad",
            rightLabel = "Handheld",
            leftSelected = isTv,
            enabled = mirror.docked && dockPad.masterEnabled && !mirror.busy,
            onLeft = { if (!isTv) onToggleMode() },
            onRight = { if (isTv) onToggleMode() },
        )
        if (!mirror.docked) {
            QuietStatus("Mode switch is available when an external display is connected.")
        }
        Text(
            if (mirror.loading) "Scanning controllers…"
            else if (mirror.restartWaiting) "Waiting for automatic mirror start…"
            else mirror.message.ifBlank { "Ready." },
            color = Palette.textMuted,
            fontSize = 12.sp,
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
        SectionHeader("Gestures", "Shortcuts on the mirrored pad while Dock Doctor is running.")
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
        SectionHeader("Extras", "Changes while docked; restored when you undock.")
        SettingRow(
            title = "Enable Extras",
            description = "Off ignores every option below.",
            checked = dockPad.systemExtrasEnabled,
            enabled = dockPad.masterEnabled && !busy,
            onCheckedChange = onSystemExtrasMaster,
        )
        dockPad.systemExtras.forEach { extra ->
            val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
            SettingRow(
                title = title,
                description = description,
                checked = extra.id in dockPad.enabledSystemExtraIds,
                enabled = dockPad.masterEnabled && dockPad.systemExtrasEnabled && !busy,
                onCheckedChange = { onToggleSystemExtra(extra.id, it) },
            )
        }
    }
}

/** Title Case titles + locked plain descriptions (periods). */
private fun extrasCopy(id: String, fallbackLabel: String, fallbackDescription: String): Pair<String, String> =
    when (id) {
        "gamepad_takeover" ->
            "Gamepad Takeover" to "Use external pads on TV instead of the built-in controls."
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
            "Restart chosen emulators when you dock or undock so they pick up the new pad layout. On force-stops the app; off leaves it alone.",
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
        DebounceField("On Connect", dockPad.connectDebounceMs, !dockPad.masterEnabled || busy, onConnectDebounce)
        DebounceField("On Disconnect", dockPad.disconnectDebounceMs, !dockPad.masterEnabled || busy, onDisconnectDebounce)
    }
}

/**
 * Number debounce editor.
 *
 * Logs proved Compose BasicTextField/TextFieldValue receive every Retroid DummyIme key event and
 * update state (6→''→44444) but the Compose field does not paint until Done. Platform EditText
 * owns the buffer and draws itself — bypass Compose text layout for this IME.
 */
@Composable
private fun DebounceField(
    title: String,
    valueMs: Long,
    disabled: Boolean,
    onChange: (Long) -> Unit,
) {
    var localText by remember { mutableStateOf(valueMs.toString()) }
    var fieldFocused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val editRef = remember { mutableStateOf<EditText?>(null) }
    // AndroidView factory runs once — listeners must read latest props via refs, not closures.
    val valueMsRef = rememberUpdatedState(valueMs)
    val onChangeRef = rememberUpdatedState(onChange)
    val committing = remember { mutableStateOf(false) }

    fun hideIme(edit: EditText) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(edit.windowToken, 0)
        Log.i("DebounceField", "$title hideIme")
    }

    fun commitFrom(raw: String, reason: String): Boolean {
        val current = valueMsRef.value
        val parsed = raw.toLongOrNull()
        Log.i("DebounceField", "$title commit($reason) raw='$raw' parsed=$parsed valueMs=$current committing=${committing.value}")
        AppLog.i("DebounceField", "$title commit($reason) raw='$raw' parsed=$parsed valueMs=$current")
        if (parsed == null) {
            val fallback = current.toString()
            localText = fallback
            editRef.value?.let { e ->
                if (e.text.toString() != fallback) e.setText(fallback)
            }
            return false
        }
        if (parsed == current) return false
        localText = parsed.toString()
        onChangeRef.value(parsed)
        return true
    }

    LaunchedEffect(valueMs) {
        if (!fieldFocused && localText.toLongOrNull() != valueMs) {
            Log.i("DebounceField", "$title syncFromStore valueMs=$valueMs localWas=$localText")
            localText = valueMs.toString()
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
                if (activity.suppressFocusAnchor) {
                    activity.suppressFocusAnchor = false
                }
            }
        }
    }

    val shape = RoundedCornerShape(8.dp)
    val digitColor = if (disabled || valueMs <= 0L) Palette.textMuted else Palette.textPrimary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.surface)
            .border(1.dp, Palette.border, shape)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "−",
                color = digitColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable(
                        enabled = !disabled && valueMs > 0L,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) {
                        val next = (valueMs - 50L).coerceAtLeast(0L)
                        localText = next.toString()
                        editRef.value?.setText(localText)
                        onChange(next)
                    },
            )
            val borderColor = if (fieldFocused) Palette.accent else Palette.borderStrong
            val padH = with(density) { 8.dp.roundToPx() }
            val padV = with(density) { 6.dp.roundToPx() }
            val radius = with(density) { 6.dp.toPx() }
            AndroidView(
                factory = { ctx ->
                    EditText(ctx).apply {
                        setText(localText)
                        setSelection(localText.length)
                        inputType = InputType.TYPE_CLASS_NUMBER
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        isSingleLine = true
                        filters = arrayOf(InputFilter.LengthFilter(6))
                        gravity = Gravity.CENTER
                        setTextColor(Palette.textPrimary.toArgb())
                        setHintTextColor(Palette.textMuted.toArgb())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                        typeface = Typeface.DEFAULT_BOLD
                        background = GradientDrawable().apply {
                            setShape(GradientDrawable.RECTANGLE)
                            cornerRadius = radius
                            setColor(Palette.surfaceRaised.toArgb())
                            setStroke(with(density) { 1.dp.roundToPx() }, borderColor.toArgb())
                        }
                        setPadding(padH, padV, padH, padV)
                        isEnabled = !disabled
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                            override fun afterTextChanged(s: Editable?) {
                                val t = s?.toString().orEmpty()
                                val digits = t.filter { it.isDigit() }.take(6)
                                if (digits != t) {
                                    s?.replace(0, s.length, digits)
                                    return
                                }
                                Log.i("DebounceField", "$title editAfterTextChanged text='$t' focused=$isFocused")
                                localText = t
                            }
                        })
                        setOnFocusChangeListener { _, hasFocus ->
                            fieldFocused = hasFocus
                            context.findMainActivity()?.suppressFocusAnchor = hasFocus
                            Log.i("DebounceField", "$title editFocus hasFocus=$hasFocus text='${text}'")
                            if (hasFocus) {
                                committing.value = false
                            } else if (!committing.value) {
                                // Commit on tap-away only; Done path sets committing to avoid double persist.
                                commitFrom(text.toString(), "focusLost")
                            } else {
                                Log.i("DebounceField", "$title focusLost skipped (already committed via Done)")
                                committing.value = false
                            }
                        }
                        setOnEditorActionListener { v, actionId, _ ->
                            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                            // DummyIme keeps sending Done after dismiss — ignore repeats.
                            if (committing.value || !v.isFocused) {
                                Log.i(
                                    "DebounceField",
                                    "$title editIME_DONE ignored committing=${committing.value} focused=${v.isFocused}",
                                )
                                hideIme(this)
                                return@setOnEditorActionListener true
                            }
                            Log.i("DebounceField", "$title editIME_DONE text='${text}'")
                            committing.value = true
                            commitFrom(text.toString(), "imeDone")
                            hideIme(this)
                            clearFocus()
                            true
                        }
                        editRef.value = this
                        Log.i("DebounceField", "$title editFactory created text='$localText'")
                    }
                },
                update = { edit ->
                    edit.isEnabled = !disabled
                    val bg = edit.background
                    if (bg is GradientDrawable) {
                        bg.setStroke(with(density) { 1.dp.roundToPx() }, borderColor.toArgb())
                    }
                    if (!edit.isFocused && edit.text.toString() != localText) {
                        edit.setText(localText)
                        edit.setSelection(localText.length)
                    }
                },
                modifier = Modifier.width(72.dp),
            )
            Text(
                "+",
                color = if (disabled) Palette.textMuted else Palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable(
                        enabled = !disabled,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) {
                        val next = valueMs + 50L
                        localText = next.toString()
                        editRef.value?.setText(localText)
                        onChange(next)
                    },
            )
            Text("ms", color = Palette.textMuted, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun MorePane(
    mirror: MirrorUiState,
    settingsViewModel: SettingsViewModel,
    onOpenMapping: () -> Unit,
    onOpenBuiltInPicker: () -> Unit,
) {
    val state by settingsViewModel.state.collectAsStateWithLifecycle()
    val dockPad = state.dockPad
    val context = LocalContext.current

    var notifications by remember { mutableStateOf<MoreNotificationState?>(null) }
    var notificationRead by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notificationRead++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notificationRead) {
        notifications = withContext(Dispatchers.IO) { readMoreNotificationState(context) }
    }
    var askedThisVisit by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askedThisVisit = true
        notificationRead++
    }

    PaneColumn {
        SectionHeader("Mapping", "Remap and test the active external pad.")
        if (mirror.externalDevice?.mappingKey != null) {
            SettingsButton("Set up controls", Palette.accentSoft, onOpenMapping)
        } else {
            QuietStatus("Connect and assign an external pad to map controls.")
        }

        SectionHeader("Rumble", "Best-effort bridge while TV pad and mirror run.")
        SettingRow(
            title = "Rumble enabled",
            description = "While TV pad and mirror are running.",
            checked = dockPad.rumbleEnabled,
            enabled = dockPad.masterEnabled,
            onCheckedChange = settingsViewModel::setRumbleEnabled,
        )
        StrengthRow(dockPad.rumbleStrength, dockPad.masterEnabled && dockPad.rumbleEnabled, settingsViewModel::setRumbleStrength)
        SettingsButton("Test rumble on source", Palette.accentSoft, { settingsViewModel.testRumble() })

        SectionHeader("Built-in pad", "Override automatic built-in detection when mirror is off.")
        SettingsButton(
            if (mirror.autoMirrorEnabled) "Built-in pad picker (when mirror off)" else "Choose built-in pad",
            Palette.surface,
            {
                if (!mirror.busy && !mirror.autoMirrorEnabled) onOpenBuiltInPicker()
            },
        )

        SectionHeader("Notifications", "Status notification while the supervisor runs.")
        QuietStatus(
            when (notifications) {
                null -> "Checking…"
                MoreNotificationState.Allowed -> "Allowed"
                MoreNotificationState.NotGranted -> "Not allowed"
                MoreNotificationState.TurnedOff -> "Turned off in system settings"
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (notifications == MoreNotificationState.NotGranted) {
                SettingsButton("Allow notifications", Palette.accentSoft, {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                })
            }
            SettingsButton("Notification settings", Palette.surface, {
                openMoreNotificationSettings(context)?.let(settingsViewModel::noteFailure)
            })
        }
        if (notifications == MoreNotificationState.NotGranted && askedThisVisit) {
            QuietStatus("Android stops asking after a refusal. Use Notification settings if needed.")
        }

        SectionHeader("Diagnostics", "Share a report for troubleshooting.")
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsButton("Share report", Palette.accentSoft, {
                settingsViewModel.prepareShare { uri -> shareMoreReport(context, uri) }
            })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                SettingsButton("Save to Downloads", Palette.surface, { settingsViewModel.saveToDownloads() })
            }
            SettingsButton("Clear logs", Palette.dangerSoft, { settingsViewModel.clearLogs() })
            if (state.working) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Palette.accent, strokeWidth = 2.dp)
            }
        }
        state.result?.let { result ->
            Text(
                result,
                color = if (state.resultIsError) Palette.danger else Palette.textSecondary,
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "Dock Doctor ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            color = Palette.textMuted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun StrengthRow(strength: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Strength %", color = Palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        SettingsButton("-", Palette.surface, { if (enabled) onChange((strength - 10).coerceIn(0, 100)) })
        Text("$strength", color = Palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        SettingsButton("+", Palette.surface, { if (enabled) onChange((strength + 10).coerceIn(0, 100)) })
    }
}

private enum class MoreNotificationState { Allowed, NotGranted, TurnedOff }

private fun readMoreNotificationState(context: Context): MoreNotificationState {
    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!granted) return MoreNotificationState.NotGranted
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return MoreNotificationState.TurnedOff
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
        if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return MoreNotificationState.TurnedOff
    }
    return MoreNotificationState.Allowed
}

private fun openMoreNotificationSettings(context: Context): String? {
    val appNotifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    val opened = runCatching { context.startActivity(appNotifications) }
        .recoverCatching { context.startActivity(appDetails) }
    return opened.exceptionOrNull()?.let { error ->
        AppLog.w("MorePane", "Could not open notification settings", error)
        "Could not open notification settings. Open the system Settings app and allow notifications for Dock Doctor."
    }
}

private fun shareMoreReport(context: Context, uri: Uri): Boolean {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Dock Doctor diagnostics")
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching { context.startActivity(Intent.createChooser(send, "Share diagnostics")) }
        .onFailure { AppLog.w("MorePane", "Could not open the share sheet", it) }
        .isSuccess
}
