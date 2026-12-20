package com.odininputmirror.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * OLED-dark handheld companion palette (Steam Deck / PULSE territory).
 * One accent: cyan. Dense settings chrome reads against near-black.
 */
private object Palette {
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
    val statusGood = Color(0xFF39FF14) // acid lime
    val statusGoodSoft = Color(0xFF0C2410)
    val statusBusy = accent
    val statusBusySoft = accentSoft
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
}

/**
 * Roles Material 3 has no slot for. Status colours are neon stoplights for Dock status: pair them
 * with text, never colour alone.
 */
@Immutable
data class DockColors(
    val textMuted: Color,
    val borderStrong: Color,
    val focus: Color,
    val focusBg: Color,
    val statusGood: Color,
    val statusGoodSoft: Color,
    val statusBusy: Color,
    val statusBusySoft: Color,
    val statusWait: Color,
    val statusWaitSoft: Color,
    val statusBad: Color,
    val statusBadSoft: Color,
    val statusOff: Color,
    val statusOffSoft: Color,
    val custom: Color,
    val customSoft: Color,
)

private val DarkDockColors =
    DockColors(
        textMuted = Palette.textMuted,
        borderStrong = Palette.borderStrong,
        focus = Palette.focus,
        focusBg = Palette.focusBg,
        statusGood = Palette.statusGood,
        statusGoodSoft = Palette.statusGoodSoft,
        statusBusy = Palette.statusBusy,
        statusBusySoft = Palette.statusBusySoft,
        statusWait = Palette.statusWait,
        statusWaitSoft = Palette.statusWaitSoft,
        statusBad = Palette.statusBad,
        statusBadSoft = Palette.statusBadSoft,
        statusOff = Palette.statusOff,
        statusOffSoft = Palette.statusOffSoft,
        custom = Palette.custom,
        customSoft = Palette.customSoft,
    )

/**
 * The app's colour roles. `background` is the screen, `surface` a card, `surfaceVariant` a raised
 * card, `outline` a border, `onSurface` / `onSurfaceVariant` primary and secondary text, `primary`
 * the accent and `primaryContainer` its soft fill, `error` / `errorContainer` danger.
 */
private val DarkColors: ColorScheme =
    darkColorScheme(
        primary = Palette.accent,
        onPrimary = Color(0xFF001018),
        primaryContainer = Palette.accentSoft,
        onPrimaryContainer = Palette.accent,
        background = Palette.screen,
        onBackground = Palette.textPrimary,
        surface = Palette.surface,
        onSurface = Palette.textPrimary,
        surfaceVariant = Palette.surfaceRaised,
        onSurfaceVariant = Palette.textSecondary,
        outline = Palette.border,
        outlineVariant = Palette.borderStrong,
        error = Palette.danger,
        errorContainer = Palette.dangerSoft,
        onErrorContainer = Palette.danger,
        scrim = Palette.scrim,
    )

private val LocalDockColors = staticCompositionLocalOf { DarkDockColors }

/** The roles in [DockColors], next to [MaterialTheme.colorScheme]. */
val MaterialTheme.dockColors: DockColors
    @Composable
    @ReadOnlyComposable
    get() = LocalDockColors.current

@Composable
fun DockDoctorTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDockColors provides DarkDockColors) {
        MaterialTheme(
            colorScheme = DarkColors,
            typography = Typography(),
            content = content,
        )
    }
}
