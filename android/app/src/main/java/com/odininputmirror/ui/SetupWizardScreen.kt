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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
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
    onOpenPlayers: () -> Unit,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    var step by remember { mutableIntStateOf(0) }
    BackHandler {
        if (step > 0) step-- else onSkip()
    }

    val titles = listOf(
        if (returningUser) "Review Setup" else "Welcome",
        "Notifications",
        "Automatic Mirror",
        "Your Pads",
        "Done",
    )
    val stepCount = titles.size

    val context = LocalContext.current
    var notifState by remember { mutableStateOf<WizardNotifState?>(null) }
    var notifRead by remember { mutableIntStateOf(0) }
    var askedNotif by remember { mutableStateOf(false) }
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
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        askedNotif = true
        notifRead++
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_mark),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                colorFilter = ColorFilter.tint(Palette.accent),
                modifier = Modifier
                    .height(16.dp)
                    .aspectRatio(1.2f, matchHeightConstraintsFirst = true),
            )
            Text(
                "Dock Doctor Setup",
                color = Palette.textMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            WizardProgressDots(step = step, total = stepCount)
        }
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll),
        ) {
            Text(
                titles[step],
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
                modifier = Modifier.offset(y = (-2).dp),
            )
            Spacer(
                Modifier.height(
                    with(LocalDensity.current) { (10.dp.toPx() - 2f).coerceAtLeast(0f).toDp() },
                ),
            )

            when (step) {
                0 -> WelcomeStep(returningUser = returningUser)
                1 -> NotificationsStep(
                    state = notifState,
                    askedThisVisit = askedNotif,
                    onAllow = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            notifRead++
                        }
                    },
                    onOpenSettings = { openWizardNotifSettings(context) },
                )
                2 -> AutomaticMirrorStep(
                    masterEnabled = masterEnabled,
                    autoMirrorEnabled = autoMirrorEnabled,
                    busy = busy,
                    onMasterChange = onMasterChange,
                    onAutoMirrorChange = onAutoMirrorChange,
                )
                3 -> PadsStep()
                else -> DoneStep(returningUser = returningUser)
            }
            Spacer(Modifier.height(20.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsButton("Skip", Palette.surface, onSkip)
            Spacer(Modifier.weight(1f))
            if (step > 0) {
                SettingsButton("Back", Palette.surface, onClick = { step-- })
            }
            when (step) {
                3 -> {
                    SettingsButton("Assign Controllers", Palette.accentSoft, onClick = onOpenPlayers)
                    SettingsButton("Next", Palette.surface, onClick = { step++ })
                }
                stepCount - 1 -> SettingsButton("Done", Palette.accentSoft, onClick = onFinished)
                0 -> SettingsButton("Get Started", Palette.accentSoft, onClick = { step++ })
                else -> SettingsButton("Next", Palette.accentSoft, onClick = { step++ })
            }
        }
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
private fun WelcomeStep(returningUser: Boolean) {
    Text(
        if (returningUser) {
            "Quick pass through the dock essentials. Change only what you need."
        } else {
            "TV-pad play when you dock. Mode swap, mirroring, and your pads, then it stays out of the way."
        },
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
    askedThisVisit: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Text(
        "Dock Doctor posts a quiet status notification while the mirror supervisor runs. Without it, only that status line is hidden. Dock and undock still work.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    WizardCard {
        Text("Status", color = Palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            when (state) {
                null -> "Checking…"
                WizardNotifState.Allowed -> "Allowed"
                WizardNotifState.NotGranted -> "Not allowed yet"
                WizardNotifState.TurnedOff -> "Turned off in system settings"
            },
            color = when (state) {
                WizardNotifState.Allowed -> Palette.statusGood
                WizardNotifState.TurnedOff -> Palette.statusWait
                WizardNotifState.NotGranted -> Palette.statusWait
                null -> Palette.textMuted
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state == WizardNotifState.NotGranted || state == null) {
                SettingsButton("Allow Notifications", Palette.accentSoft, onAllow)
            }
            SettingsButton(
                "Notification Settings",
                if (state == WizardNotifState.Allowed) Palette.surface else Palette.accentSoft,
                onOpenSettings,
            )
        }
        if (state == WizardNotifState.NotGranted && askedThisVisit) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Android may stop prompting after a refusal. Use Notification Settings if nothing appeared.",
                color = Palette.textMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(
        "You can change this later under Settings.",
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
    Text(
        "When an HDMI display connects, Dock Doctor can enter TV-pad mode and start mirroring assigned pads. Leave these on unless you want to drive everything by hand.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    SettingRow(
        title = "Enable Dock Doctor",
        description = "Master switch for docked play features.",
        checked = masterEnabled,
        enabled = !busy,
        onCheckedChange = onMasterChange,
    )
    Spacer(Modifier.height(10.dp))
    SettingRow(
        title = "Automatic Mirror",
        description = "Start mirroring when docked and pads are ready.",
        checked = autoMirrorEnabled,
        enabled = !busy && masterEnabled,
        onCheckedChange = onAutoMirrorChange,
    )
    Spacer(Modifier.height(14.dp))
    WizardCard {
        WizardBullet("Dock with HDMI to an external display")
        WizardBullet("Assigned pads pick up their TV-pad slots")
        WizardBullet("Undock returns you to handheld")
    }
}

@Composable
private fun PadsStep() {
    Text(
        "Connect the Bluetooth or USB pads you actually use, then assign controller slots 1–4. After any slot is set, pads that are not listed are ignored.",
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    WizardCard {
        Text("Tips", color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(10.dp))
        WizardBullet("Wake or pair pads before assigning")
        WizardBullet("Use Assign Controllers to open the Controllers tab")
        WizardBullet("You can finish assignment later and come back")
    }
    Spacer(Modifier.height(12.dp))
    Text(
        "Only assigned pads participate in mirroring and extras after setup.",
        color = Palette.textMuted,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

@Composable
private fun DoneStep(returningUser: Boolean) {
    Text(
        if (returningUser) {
            "Setup checklist reviewed. Next time: dock, turn pads on, play."
        } else {
            "You are set. Next time: dock, turn pads on, play."
        },
        color = Palette.textSecondary,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    WizardCard {
        Text("Reminders", color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(10.dp))
        WizardBulletAnnotated(
            dockToSetupLine("Re-open this walkthrough from Dock ", " Setup"),
        )
        WizardBullet("Tweaks live under Dock, Controllers, and Settings")
        WizardBullet("Optional extras and emulator hooks stay off until you want them")
    }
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
