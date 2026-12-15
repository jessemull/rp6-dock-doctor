package com.odininputmirror.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * OLED-dark handheld companion palette (Steam Deck / PULSE territory).
 * One accent: cyan. Dense settings chrome reads against near-black.
 */
object Palette {
    val screen = Color(0xFF050608)
    val surface = Color(0xFF101218)
    val surfaceRaised = Color(0xFF161A22)
    val border = Color(0xFF2A303C)
    val borderStrong = Color(0xFF3D4656)
    val textPrimary = Color(0xFFF2F4F8)
    val textSecondary = Color(0xFFA8B0C0)
    val textMuted = Color(0xFF6E7686)
    val accent = Color(0xFF3DDCFF)
    val accentSoft = Color(0xFF123038)
    val danger = Color(0xFFFF6B73)
    val dangerSoft = Color(0xFF3A1518)
    /** Neon stoplights for Dock status — pair with text, never color alone. */
    val statusGood = Color(0xFF39FF14) // acid lime
    val statusGoodSoft = Color(0xFF0C2410)
    val statusWait = Color(0xFFFFC857) // brass amber
    val statusWaitSoft = Color(0xFF2A1E08)
    val statusBad = Color(0xFFFF2A6D) // hot magenta-red
    val statusBadSoft = Color(0xFF2A0A14)
    val statusOff = Color(0xFF7A8499) // steel
    val statusOffSoft = Color(0xFF161A22)
    val focus = Color(0xFF7AE7FF)
    val focusBg = Color(0xFF152028)
    val scrim = Color(0xCC020304)
    val custom = Color(0xFF4ADE80)
    val customSoft = Color(0xFF102418)
    // P1 / assigned-slot highlight (was "favorite" gold — kept as a warm secondary cue).
    val favorite = Color(0xFF3DDCFF)
    val favoriteSoft = Color(0xFF123038)
    val favoriteFocus = Color(0xFF7AE7FF)
    val favoriteFocusBg = Color(0xFF152028)
}

private val DarkColors = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Color(0xFF001018),
    background = Palette.screen,
    onBackground = Palette.textPrimary,
    surface = Palette.surface,
    onSurface = Palette.textPrimary,
    surfaceVariant = Palette.surfaceRaised,
    onSurfaceVariant = Palette.textSecondary,
    outline = Palette.border,
    error = Palette.danger,
)

@Composable
fun DockingEnhancerTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography(),
        content = content,
    )
}
