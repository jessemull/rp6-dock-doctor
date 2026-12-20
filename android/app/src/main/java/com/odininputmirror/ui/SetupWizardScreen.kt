package com.odininputmirror.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odininputmirror.R
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Skippable first-run setup. Reuses the same notification and automatic-mirror settings as the rail. */
@Composable
fun SetupWizardScreen(
    returningUser: Boolean,
    autoMirrorEnabled: Boolean,
    busy: Boolean,
    onAutoMirrorChange: (Boolean) -> Unit,
    controllersViewModel: ControllersViewModel,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    val leaveLabel = if (returningUser) "Cancel" else "Skip"
    val requestLeave = { confirmLeave = true }
    BackHandler {
        if (step > 0) step-- else requestLeave()
    }

    val titles =
        listOf(
            if (returningUser) "Review Setup" else "Welcome",
            "Notifications",
            "Automatic Forwarding",
            "Controllers",
        )
    val stepCount = titles.size
    val controllersStep = stepCount - 1
    if (step >= stepCount) step = controllersStep

    val context = LocalContext.current
    var notifState by remember { mutableStateOf<AppNotificationState?>(null) }
    var notifRead by remember { mutableIntStateOf(0) }
    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { notifRead++ }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) notifRead++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(notifRead) {
        notifState = withContext(Dispatchers.IO) { readAppNotificationState(context) }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        WizardStepHeader(
            title = titles[step],
            step = step,
            stepCount = stepCount,
            notifState = notifState,
        )
        Spacer(Modifier.height(10.dp))

        if (step == controllersStep) {
            ControllersStepIntro()
            Spacer(Modifier.height(12.dp))
            ControllersScreen(
                viewModel = controllersViewModel,
                embedded = true,
                showHeader = false,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
            )
        } else {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll),
            ) {
                when (step) {
                    0 -> WelcomeStep()
                    1 ->
                        NotificationsStep(
                            state = notifState,
                            onEnable = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openAppNotificationSettings(context, "SetupWizard")
                                }
                            },
                        )
                    else ->
                        AutomaticMirrorStep(
                            autoMirrorEnabled = autoMirrorEnabled,
                            busy = busy,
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
            SettingsButton(leaveLabel, MaterialTheme.colorScheme.surface, onClick = requestLeave)
            Spacer(Modifier.weight(1f))
            if (step > 0) {
                SettingsButton("Back", MaterialTheme.colorScheme.surface, onClick = { step-- })
            }
            when (step) {
                stepCount - 1 ->
                    SettingsButton(
                        "Done",
                        MaterialTheme.colorScheme.primaryContainer,
                        onClick = onFinished,
                    )
                0 -> SettingsButton("Get Started", MaterialTheme.colorScheme.primaryContainer, onClick = { step++ })
                else -> SettingsButton("Next", MaterialTheme.colorScheme.primaryContainer, onClick = { step++ })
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
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                "Leave setup?",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Settings you already changed are still applied.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                // Same order as the wizard footer: leave action, then continue.
                SettingsButton(leaveLabel, MaterialTheme.colorScheme.surface, onClick = onLeave)
                SettingsButton("Stay", MaterialTheme.colorScheme.primaryContainer, onClick = onStay)
            }
        }
    }
}

@Composable
private fun WizardStepHeader(
    title: String,
    step: Int,
    stepCount: Int,
    notifState: AppNotificationState?,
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
                contentScale = ContentScale.Fit,
                modifier =
                    Modifier
                        .height(markHeight)
                        .aspectRatio(512f / 478f, matchHeightConstraintsFirst = true),
            )
        }
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .onSizeChanged { titleBlockHeightPx = it.height },
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style =
                        TextStyle(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 26.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle =
                                LineHeightStyle(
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
                color = MaterialTheme.dockColors.textMuted,
                style =
                    TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 14.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle =
                            LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                    ),
                modifier =
                    Modifier.offset(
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
private fun WizardProgressDots(
    step: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val active = i == step
            val done = i < step
            Box(
                modifier =
                    Modifier
                        .height(6.dp)
                        .width(if (active) 18.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> MaterialTheme.colorScheme.primary
                                done -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outline
                            },
                        ),
            )
        }
    }
}

@Composable
private fun WelcomeStep() {
    Text(
        "Dock a display and keep playing like a console. RP6 Dock Doctor handles mode swap, " +
            "controller forwarding, gestures, and optional dock extras. Assign your controllers once and " +
            "auto-connect on dock.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(12.dp))
    WizardCard {
        Text(
            "The setup wizard will help you:",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(10.dp))
        WizardBullet("Set the required permissions for RP6 Dock Doctor including notifications.")
        WizardBullet("Choose whether automatic forwarding starts when you dock.")
        WizardBullet("Assign any connected controllers to slots 1-4.")
    }
    Spacer(Modifier.height(14.dp))
    Text(
        dockToSetupLine("You can skip and reopen anytime from Dock ", " Setup."),
        color = MaterialTheme.dockColors.textMuted,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

@Composable
private fun NotificationsStep(
    state: AppNotificationState?,
    onEnable: () -> Unit,
) {
    Text(
        "RP6 Dock Doctor uses a status notification to tell you when forwarding is waiting, active, or failed.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    val buttonLabel =
        if (state == AppNotificationState.Allowed) {
            "Disable Notifications"
        } else {
            "Enable Notifications"
        }
    SettingsButton(buttonLabel, MaterialTheme.colorScheme.primaryContainer, onEnable)
    Spacer(Modifier.height(12.dp))
    Text(
        "Or tap Next to continue without them.",
        color = MaterialTheme.dockColors.textMuted,
        fontSize = 13.sp,
    )
}

@Composable
private fun AutomaticMirrorStep(
    autoMirrorEnabled: Boolean,
    busy: Boolean,
    onAutoMirrorChange: (Boolean) -> Unit,
) {
    Text(
        "When an HDMI display connects, RP6 Dock Doctor can enter TV-controller mode and forward assigned controllers to the built-in pad. Leave this on unless you want to drive everything by hand.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
    Spacer(Modifier.height(16.dp))
    SettingRow(
        title = "Automatic Forwarding",
        description = "When docked, forward the assigned controller to the built-in pad.",
        checked = autoMirrorEnabled,
        enabled = !busy,
        onCheckedChange = onAutoMirrorChange,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        "Or tap Next to leave this as-is.",
        color = MaterialTheme.dockColors.textMuted,
        fontSize = 13.sp,
    )
}

@Composable
private fun ControllersStepIntro() {
    Text(
        "Assign connected controllers to controller 1–4. " +
            "Controller 1 is forwarded to the built-in pad; 2–4 become dock controllers.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    )
}

@Composable
private fun WizardCard(content: @Composable () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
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
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .padding(top = 7.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
        )
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Unicode → sits low on the Latin baseline; nudge it up to optical middle. */
private fun dockToSetupLine(
    before: String,
    after: String,
) = buildAnnotatedString {
    append(before)
    withStyle(SpanStyle(baselineShift = BaselineShift(0.12f))) {
        append("→")
    }
    append(after)
}

@Composable
private fun WizardNotifBadge(
    state: AppNotificationState?,
    modifier: Modifier = Modifier,
) {
    val (label, tone) =
        when (state) {
            null -> "Checking…" to StatusTone.Off
            AppNotificationState.Allowed -> "Allowed" to StatusTone.Good
            AppNotificationState.NotGranted -> "Not Allowed" to StatusTone.Wait
            AppNotificationState.TurnedOff -> "Turned Off" to StatusTone.Wait
        }
    val (toneColor, toneSoft) =
        when (tone) {
            StatusTone.Good -> MaterialTheme.dockColors.statusGood to MaterialTheme.dockColors.statusGoodSoft
            StatusTone.Wait -> MaterialTheme.dockColors.statusWait to MaterialTheme.dockColors.statusWaitSoft
            StatusTone.Bad -> MaterialTheme.dockColors.statusBad to MaterialTheme.dockColors.statusBadSoft
            StatusTone.Off -> MaterialTheme.dockColors.statusOff to MaterialTheme.dockColors.statusOffSoft
        }
    Text(
        label,
        color = toneColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 11.sp,
        maxLines = 1,
        modifier =
            modifier
                .clip(RoundedCornerShape(999.dp))
                .background(toneSoft.copy(alpha = 0.55f))
                .border(1.dp, toneColor.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
