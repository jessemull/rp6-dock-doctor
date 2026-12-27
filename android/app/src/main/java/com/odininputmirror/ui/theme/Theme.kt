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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.odininputmirror.R

/**
 * Linear-style dark palette: a near-black canvas, a charcoal surface ladder with hairline borders,
 * four steps of gray ink and one slate-blue accent.
 */
private object Palette {
    val screen = Color(0xFF010102)
    val surface = Color(0xFF0F1011)
    val surfaceRaised = Color(0xFF141516)
    val border = Color(0xFF23252A)
    val borderStrong = Color(0xFF34343A)
    val textPrimary = Color(0xFFF7F8F8)
    val textSecondary = Color(0xFF8A8F98)
    val textMuted = Color(0xFF62666D)
    val accent = Color(0xFF3D5670)
    val accentSoft = Color(0xFF1A222B)
    val danger = Color(0xFFFF6B73)
    val dangerSoft = Color(0xFF3A1518)
    val statusGood = Color(0xFF4CB782)
    val statusGoodSoft = Color(0xFF0F2419)
    val statusBusy = accent
    val statusBusySoft = accentSoft
    val statusWait = Color(0xFFE2B340)
    val statusWaitSoft = Color(0xFF2A2210)
    val statusBad = Color(0xFFE5484D)
    val statusBadSoft = Color(0xFF2A1213)
    val dangerLabel = Color(0xFFB83C4E)
    val statusOff = Color(0xFF8A8F98)
    val statusOffSoft = Color(0xFF18191A)
    val focus = Color(0xFF6A829C)
    val focusBg = Color(0xFF18191A)
    val scrim = Color(0xCC020304)
    val custom = Color(0xFF4ADE80)
    val customSoft = Color(0xFF102418)
}

/**
 * Roles Material 3 has no slot for. Status colours are muted stoplights for Dock status: pair them
 * with text, never colour alone.
 */
@Immutable
data class DockColors(
    val textMuted: Color,
    val borderStrong: Color,
    val focus: Color,
    val focusBg: Color,
    // Neutral emphasis for pressed, selected and lit states. Blue is kept for focus, toggles and filled buttons.
    val highlight: Color,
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
    // Destructive button labels; kept apart from statusBad so status dots keep their muted red.
    val dangerLabel: Color,
    val custom: Color,
    val customSoft: Color,
)

private val DarkDockColors =
    DockColors(
        textMuted = Palette.textMuted,
        borderStrong = Palette.borderStrong,
        focus = Palette.focus,
        focusBg = Palette.focusBg,
        highlight = Palette.textPrimary,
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
        dangerLabel = Palette.dangerLabel,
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
        onPrimary = Palette.textPrimary,
        primaryContainer = Palette.accentSoft,
        onPrimaryContainer = Palette.focus,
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

/** Inter, bundled at `res/font/inter_*.ttf`. See `third-party/inter/NOTICE.md`. */
val Inter =
    FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
    )

private fun TextStyle.inter() = copy(fontFamily = Inter, letterSpacing = 0.sp)

private val DockTypography: Typography =
    Typography().run {
        copy(
            displayLarge = displayLarge.inter(),
            displayMedium = displayMedium.inter(),
            displaySmall = displaySmall.inter(),
            headlineLarge = headlineLarge.inter(),
            headlineMedium = headlineMedium.inter(),
            headlineSmall = headlineSmall.inter(),
            titleLarge = titleLarge.inter(),
            titleMedium = titleMedium.inter(),
            titleSmall = titleSmall.inter(),
            bodyLarge = bodyLarge.inter(),
            bodyMedium = bodyMedium.inter(),
            bodySmall = bodySmall.inter(),
            labelLarge = labelLarge.inter(),
            labelMedium = labelMedium.inter(),
            labelSmall = labelSmall.inter(),
        )
    }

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
            typography = DockTypography,
            content = content,
        )
    }
}
