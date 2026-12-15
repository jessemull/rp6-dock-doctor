package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.ui.theme.Palette

/**
 * Skippable first-run / re-openable Dock Doctor setup. Dock story first, then players.
 */
@Composable
fun SetupWizardScreen(
    onOpenPlayers: () -> Unit,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    var step by remember { mutableIntStateOf(0) }
    BackHandler {
        if (step > 0) step-- else onSkip()
    }

    val titles = listOf(
        "Welcome",
        "Notifications",
        "Automatic Mirror",
        "Your Pads",
        "Done",
    )
    val bodies = listOf(
        "Dock Doctor makes TV-pad play work when you dock — mode swap, mirroring, gestures, and optional extras — then gets out of the way.",
        "Allow notifications so the foreground supervisor can keep mirroring while you play. You can change this later under settings.",
        "Leave automatic mirror on. When an HDMI display connects, the app enters TV-pad mode and starts the mirror for assigned pads.",
        "Connect the pads you actually use, then assign controller 1–4. After any slot is set, unlisted pads are ignored.",
        "Next time: dock, turn pads on, play. Re-open setup anytime from dock → setup.",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp),
    ) {
        Text("Dock Doctor Setup", color = Palette.textMuted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Text(titles[step], color = Palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(bodies[step], color = Palette.textSecondary, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingsButton("Skip", Palette.surface, onSkip)
            Spacer(Modifier.weight(1f))
            when (step) {
                3 -> {
                    SettingsButton("Assign Controllers", Palette.accentSoft, onClick = onOpenPlayers)
                    SettingsButton("Next", Palette.surface, onClick = { step++ })
                }
                titles.lastIndex -> SettingsButton("Done", Palette.accentSoft, onClick = onFinished)
                else -> SettingsButton("Next", Palette.accentSoft, onClick = { step++ })
            }
        }
    }
}
