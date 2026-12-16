package com.odininputmirror.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.R
import com.odininputmirror.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Skippable first-run / re-openable Dock Doctor setup. Dock story first, then players.
 * Reuses real settings actions (notifications, master, automatic mirror) instead of a
 * parallel settings system.
 */
@Composable
fun SetupWizardScreen(
    returningUser: Boolean,
    masterEnabled: Boolean,
    autoMirrorEnabled: Boolean,
    busy: Boolean,
    onMasterChange: (Boolean) -> Unit,
    onAutoMirrorChange: (Boolean) -> Unit,
    controllersViewModel: ControllersViewModel,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    // Saveable: returning from system notification settings can recreate the Activity; plain
    // remember would drop you back on Welcome while wizardOpen itself survives.
    var step by rememberSaveable { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    val leaveLabel = if (returningUser) "Cancel" else "Skip"
    val requestLeave = { confirmLeave = true }
    BackHandler {
        if (step > 0) step-- else requestLeave()
    }

    val titles = listOf(
        if (returningUser) "Review Setup" else "Welcome",
        "Notifications",
        "Automatic Mirror",
        "Controllers",
    )
    val stepCount = titles.size
    val controllersStep = stepCount - 1
    // Drop a saveable index that still pointed at the old Done page after that step was removed.
    if (step >= stepCount) step = controllersStep

    val context = LocalContext.current
    var notifState by remember { mutableStateOf<WizardNotifState?>(null) }
    var notifRead by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notifRead++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notifRead) {
        notifState = withContext(Dispatchers.IO) { readWizardNotifState(context) }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        WizardStepHeader(
            title = titles[step],
            step = step,
            stepCount = stepCount,
            notifState = notifState,
        )
        Spacer(
            Modifier.height(
                with(LocalDensity.current) { (10.dp.toPx() - 2f + 1f).coerceAtLeast(0f).toDp() },
            ),
        )

        if (step == controllersStep) {
            ControllersStepIntro()
            Spacer(Modifier.height(12.dp))
            ControllersScreen(
                viewModel = controllersViewModel,
                embedded = true,
                showHeader = false,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll),
            ) {
                when (step) {
                    0 -> WelcomeStep()
                    1 -> NotificationsStep(
                        state = notifState,
                        onOpenSettings = { openWizardNotifSettings(context) },
                    )
                    else -> AutomaticMirrorStep(
                        masterEnabled = masterEnabled,
                        autoMirrorEnabled = autoMirrorEnabled,
                        busy = busy,
                        onMasterChange = onMasterChange,
                        onAutoMirrorChange = onAutoMirrorChange,
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsButton(leaveLabel, Palette.surface, onClick = requestLeave)
            Spacer(Modifier.weight(1f))
            if (step > 0) {
                SettingsButton("Back", Palette.surface, onClick = { step-- })
            }
            when (step) {
                stepCount - 1 -> SettingsButton("Done", Palette.accentSoft, onClick = onFinished)
                0 -> SettingsButton("Get Started", Palette.accentSoft, onClick = { step++ })
                else -> SettingsButton("Next", Palette.accentSoft, onClick = { step++ })
            }
        }
    }

    if (confirmLeave) {
        WizardLeaveConfirmDialog(
            leaveLabel = leaveLabel,
            onStay = { confirmLeave = false },
            onLeave = {
                confirmLeave = false
                onSkip()
            },
        )
    }
}

@Composable
private fun WizardLeaveConfirmDialog(
    leaveLabel: String,
    onStay: () -> Unit,
    onLeave: () -> Unit,
) {
    Dialog(onDismissRequest = onStay) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.surface)
                .border(1.dp, Palette.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                "Leave setup?",
                color = Palette.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Settings you already changed are still applied.",
                color = Palette.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                // Same order as the wizard footer: leave action, then continue.
                SettingsButton(leaveLabel, Palette.surface, onClick = onLeave)
                SettingsButton("Stay", Palette.accentSoft, onClick = onStay)
            }
        }
    }
}

@Composable
private fun WizardStepHeader(
    title: String,
    step: Int,
    stepCount: Int,
    notifState: WizardNotifState?,
) {
    val density = LocalDensity.current
    var titleBlockHeightPx by remember { mutableIntStateOf(0) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (titleBlockHeightPx > 0) {
            // Optical: full title+step height reads oversized next to the type.
            val markHeight = with(density) { (titleBlockHeightPx * 0.72f + 4f).toDp() }
            Image(
                painter = painterResource(R.drawable.ic_launcher_mark),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                colorFilter = ColorFilter.tint(Palette.accent),
                modifier = Modifier
                    .height(markHeight)
                    .aspectRatio(1.2f, matchHeightConstraintsFirst = true),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { titleBlockHeightPx = it.height },
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title,
                    color = Palette.textPrimary,
                    style = TextStyle(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 26.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
                if (step == 1) {
                    WizardNotifBadge(
                        state = notifState,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            Text(
                "Step ${step + 1} of $stepCount",
                color = Palette.textMuted,
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 14.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                modifier = Modifier.offset(
                    y = with(density) { (-2).dp + 1.toDp() },
                ),
            )
        }
        WizardProgressDots(
            step = step,
            total = stepCount,
            modifier = Modifier.padding(end = 6.dp),
        )
    }
}

@Composable
private fun WizardProgressDots(step: Int, total: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val active = i == step
            val done = i < step
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(if (active) 18.dp else 6.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            active -> Palette.accent
                            done -> Palette.accent.copy(alpha = 0.45f)
                            else -> Palette.border
                        },
                    ),
            )
        }
    }
}

@Composable
private fun WelcomeStep() {
    Text(
        "Dock a display and keep playing like a console. Dock Doctor handles mode swap, " +
            "mirroring, gestures, and optional dock extras. Assign your controllers once and " +
            "auto-connect on dock.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(12.dp))
    WizardCard {
        Text(
            "The setup wizard will help you:",
            color = Palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(10.dp))
        WizardBullet("Set the required permissions for Dock Doctor including notifications.")
        WizardBullet("Turn on the automatic mirror for docking.")
        WizardBullet("Assign any connected controllers to slots 1-4.")
    }
    Spacer(Modifier.height(14.dp))
    Text(
        dockToSetupLine("You can skip and reopen anytime from Dock ", " Setup."),
        color = Palette.textMuted,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

@Composable
private fun NotificationsStep(
    state: WizardNotifState?,
    onOpenSettings: () -> Unit,
) {
    Text(
        "Dock Doctor uses a status notification to tell you when the mirror is waiting, active, or failed.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    val buttonLabel = if (state == WizardNotifState.Allowed) {
        "Disable Notifications"
    } else {
        "Enable Notifications"
    }
    SettingsButton(buttonLabel, Palette.accentSoft, onOpenSettings)
    Spacer(Modifier.height(12.dp))
    Text(
        "Or tap Next to continue without them.",
        color = Palette.textMuted,
        fontSize = 13.sp,
    )
}

@Composable
private fun AutomaticMirrorStep(
    masterEnabled: Boolean,
    autoMirrorEnabled: Boolean,
    busy: Boolean,
    onMasterChange: (Boolean) -> Unit,
    onAutoMirrorChange: (Boolean) -> Unit,
) {
    // No master toggle on this step — turn Dock Doctor on so Automatic Mirror is usable.
    LaunchedEffect(masterEnabled) {
        if (!masterEnabled) onMasterChange(true)
    }
    Text(
        "When an HDMI display connects, Dock Doctor can enter TV-controller mode and start mirroring assigned controllers. Leave this on unless you want to drive everything by hand.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    SettingRow(
        title = "Automatic Mirror",
        description = "Start mirroring when docked and controllers are ready.",
        checked = autoMirrorEnabled,
        enabled = !busy,
        onCheckedChange = onAutoMirrorChange,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        "Or tap Next to leave this as-is.",
        color = Palette.textMuted,
        fontSize = 13.sp,
    )
}

@Composable
private fun ControllersStepIntro() {
    Text(
        "Assign connected controllers to controller 1–4. " +
            "Controller 1 mirrors onto the built-in pad; 2–4 become dock controllers.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
}

@Composable
private fun WizardCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.surface)
            .border(1.dp, Palette.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        content()
    }
}

@Composable
private fun WizardBullet(text: String) {
    WizardBulletAnnotated(buildAnnotatedString { append(text) })
}

@Composable
private fun WizardBulletAnnotated(text: AnnotatedString) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(Palette.accent),
        )
        Text(
            text,
            color = Palette.textSecondary,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Unicode → sits low on the Latin baseline; nudge it up to optical middle. */
private fun dockToSetupLine(before: String, after: String) = buildAnnotatedString {
    append(before)
    withStyle(SpanStyle(baselineShift = BaselineShift(0.12f))) {
        append("→")
    }
    append(after)
}

@Composable
private fun WizardNotifBadge(
    state: WizardNotifState?,
    modifier: Modifier = Modifier,
) {
    val (label, tone) = when (state) {
        null -> "Checking…" to StatusTone.Off
        WizardNotifState.Allowed -> "Allowed" to StatusTone.Good
        WizardNotifState.NotGranted -> "Not Allowed" to StatusTone.Wait
        WizardNotifState.TurnedOff -> "Turned Off" to StatusTone.Wait
    }
    val (toneColor, toneSoft) = when (tone) {
        StatusTone.Good -> Palette.statusGood to Palette.statusGoodSoft
        StatusTone.Wait -> Palette.statusWait to Palette.statusWaitSoft
        StatusTone.Bad -> Palette.statusBad to Palette.statusBadSoft
        StatusTone.Off -> Palette.statusOff to Palette.statusOffSoft
    }
    Text(
        label,
        color = toneColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 11.sp,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(toneSoft.copy(alpha = 0.55f))
            .border(1.dp, toneColor.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private enum class WizardNotifState { Allowed, NotGranted, TurnedOff }

private fun readWizardNotifState(context: Context): WizardNotifState {
    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!granted) return WizardNotifState.NotGranted
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return WizardNotifState.TurnedOff
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
        if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return WizardNotifState.TurnedOff
    }
    return WizardNotifState.Allowed
}

private fun openWizardNotifSettings(context: Context) {
    val appNotifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    val appDetails = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    runCatching { context.startActivity(appNotifications) }
        .recoverCatching { context.startActivity(appDetails) }
}
