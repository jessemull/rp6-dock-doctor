package com.odininputmirror.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
private object DarkPalette {
    val screen = Color(0xFF010102)
    val surface = Color(0xFF0F1011)
    val surfaceRaised = Color(0xFF141516)
    val border = Color(0xFF23252A)
    val borderStrong = Color(0xFF34343A)
    val textPrimary = Color(0xFFF7F8F8)
    val titleLead = Color(0xFFBFC3CA)
    val textSecondary = Color(0xFF8A8F98)
    val textMuted = Color(0xFF62666D)
    val accent = Color(0xFF3D5670)
    val accentSoft = Color(0xFF1A222B)
    val danger = Color(0xFFFF6B73)
    val dangerSoft = Color(0xFF3A1518)
    val statusGood = Color(0xFF4CB782)
    val statusBusy = accent
    val statusWait = Color(0xFFE2B340)
    val statusBad = Color(0xFFE5484D)
    val dangerLabel = Color(0xFFB83C4E)
    val statusOff = Color(0xFF8A8F98)
    val focus = Color(0xFF6A829C)
    val focusBg = Color(0xFF18191A)
    val scrim = Color(0xCC020304)
}

/** The same ladder in light: white cards on a grey canvas, dark ink, and the dark palette's accent. */
private object LightPalette {
    val screen = Color(0xFFE4E6EA)
    val surface = Color(0xFFFFFFFF)
    val surfaceRaised = Color(0xFFF0F1F3)
    val border = Color(0xFFCACFD5)
    val borderStrong = Color(0xFFB8BEC6)
    val textPrimary = Color(0xFF17181A)
    val textSecondary = Color(0xFF565B64)
    val textMuted = Color(0xFF5F646D)
    val accent = DarkPalette.accent
    val accentSoft = Color(0xFFE3EAF1)
    val danger = Color(0xFFBC2631)
    val dangerSoft = Color(0xFFFBE9EA)
    val statusGood = Color(0xFF1A7046)
    val statusBusy = accent
    val statusWait = Color(0xFFB87400)
    val statusBad = danger
    val dangerLabel = Color(0xFFB3303F)
    val statusOff = textMuted
    val focus = Color(0xFF1F5FBF)
    val focusBg = Color(0xFFDCE8FA)
    val railOpen = Color(0xFFD3D7DD)
    val railFocus = Color(0xFF4F6B88)
    val railFocusBg = Color(0xFFE9EDF2)
    val scrim = DarkPalette.scrim
    val onAccentMark = Color(0xFFC5CBD3)
    val disabledTrackOn = Color(0xFF7F90A2)
    val padLine = Color(0xFF808080)
    val padAccent = DarkPalette.focus
}

/** Text on the accent, which is the same blue in both themes. */
private val OnAccent = DarkPalette.textPrimary

/**
 * Roles Material 3 has no slot for. Status colours are muted stoplights for Dock status: pair them
 * with text, never colour alone.
 */
@Immutable
data class DockColors(
    val textMuted: Color,
    // The first word of the rail's title: a step below the second in dark, the accent in light.
    val titleLead: Color,
    val borderStrong: Color,
    val focus: Color,
    val focusBg: Color,
    // The open tab in the rail, and the ring and fill of the one with focus.
    val railOpen: Color,
    val railFocus: Color,
    val railFocusBg: Color,
    // Between the focus ring and a button's fill, where the ring alone is too close to the fill to see.
    val focusGap: Color,
    // Neutral emphasis for pressed, selected and lit states. Blue is kept for focus, toggles and filled buttons.
    val highlight: Color,
    val statusGood: Color,
    val statusBusy: Color,
    val statusWait: Color,
    val statusBad: Color,
    val statusOff: Color,
    // Destructive button labels; kept apart from statusBad so status dots keep their muted red.
    val dangerLabel: Color,
    // A lit tile's arrow, on the accent.
    val onAccentMark: Color,
    // The mapping screen's lines and lit parts. The pad stays dark in both themes, so these have to show
    // on it as well as on the screen behind it.
    val padLine: Color,
    val padAccent: Color,
    // A toggle that is on but cannot be changed.
    val disabledTrackOn: Color,
    val disabledThumbOn: Color,
    // A number box's text cursor and handles, what is behind selected digits, and its number while it
    // cannot be changed.
    val fieldCursor: Color,
    val fieldSelection: Color,
    val fieldTextDisabled: Color,
)

private val DarkDockColors =
    DockColors(
        textMuted = DarkPalette.textMuted,
        titleLead = DarkPalette.titleLead,
        borderStrong = DarkPalette.borderStrong,
        focus = DarkPalette.focus,
        focusBg = DarkPalette.focusBg,
        railOpen = DarkPalette.surfaceRaised,
        railFocus = DarkPalette.focus,
        railFocusBg = DarkPalette.focusBg,
        focusGap = Color.Transparent,
        highlight = DarkPalette.textPrimary,
        statusGood = DarkPalette.statusGood,
        statusBusy = DarkPalette.statusBusy,
        statusWait = DarkPalette.statusWait,
        statusBad = DarkPalette.statusBad,
        statusOff = DarkPalette.statusOff,
        dangerLabel = DarkPalette.dangerLabel,
        onAccentMark = lerp(DarkPalette.textSecondary, OnAccent, 0.12f),
        padLine = DarkPalette.textSecondary,
        padAccent = DarkPalette.focus,
        disabledTrackOn = DarkPalette.accent.copy(alpha = 0.4f),
        disabledThumbOn = OnAccent.copy(alpha = 0.5f),
        // The accent of Android's own dark theme, and its selection.
        fieldCursor = Color(0xFF80CBC4),
        fieldSelection = Color(0xFF80CBC4).copy(alpha = 0.4f),
        fieldTextDisabled = DarkPalette.textPrimary,
    )

private val LightDockColors =
    DockColors(
        textMuted = LightPalette.textMuted,
        titleLead = LightPalette.accent,
        borderStrong = LightPalette.borderStrong,
        focus = LightPalette.focus,
        focusBg = LightPalette.focusBg,
        railOpen = LightPalette.railOpen,
        railFocus = LightPalette.railFocus,
        railFocusBg = LightPalette.railFocusBg,
        focusGap = Color.White,
        highlight = LightPalette.textPrimary,
        statusGood = LightPalette.statusGood,
        statusBusy = LightPalette.statusBusy,
        statusWait = LightPalette.statusWait,
        statusBad = LightPalette.statusBad,
        statusOff = LightPalette.statusOff,
        dangerLabel = LightPalette.dangerLabel,
        onAccentMark = LightPalette.onAccentMark,
        padLine = LightPalette.padLine,
        padAccent = LightPalette.padAccent,
        disabledTrackOn = LightPalette.disabledTrackOn,
        disabledThumbOn = Color.White,
        fieldCursor = LightPalette.textPrimary,
        // The selection of Android's own light theme.
        fieldSelection = Color(0xFF008577).copy(alpha = 0.4f),
        fieldTextDisabled = LightPalette.textMuted,
    )

/**
 * The app's colour roles. `background` is the screen, `surface` a card, `surfaceVariant` a raised
 * card, `outline` a border, `onSurface` / `onSurfaceVariant` primary and secondary text, `primary`
 * the accent and `primaryContainer` its soft fill, `error` / `errorContainer` danger.
 */
private val DarkColors: ColorScheme =
    darkColorScheme(
        primary = DarkPalette.accent,
        onPrimary = OnAccent,
        primaryContainer = DarkPalette.accentSoft,
        onPrimaryContainer = DarkPalette.focus,
        background = DarkPalette.screen,
        onBackground = DarkPalette.textPrimary,
        surface = DarkPalette.surface,
        onSurface = DarkPalette.textPrimary,
        surfaceVariant = DarkPalette.surfaceRaised,
        onSurfaceVariant = DarkPalette.textSecondary,
        outline = DarkPalette.border,
        outlineVariant = DarkPalette.borderStrong,
        error = DarkPalette.danger,
        onError = Color.White,
        errorContainer = DarkPalette.dangerSoft,
        onErrorContainer = DarkPalette.danger,
        scrim = DarkPalette.scrim,
    )

private val LightColors: ColorScheme =
    lightColorScheme(
        primary = LightPalette.accent,
        onPrimary = OnAccent,
        primaryContainer = LightPalette.accentSoft,
        onPrimaryContainer = LightPalette.focus,
        background = LightPalette.screen,
        onBackground = LightPalette.textPrimary,
        surface = LightPalette.surface,
        onSurface = LightPalette.textPrimary,
        surfaceVariant = LightPalette.surfaceRaised,
        onSurfaceVariant = LightPalette.textSecondary,
        outline = LightPalette.border,
        outlineVariant = LightPalette.borderStrong,
        error = LightPalette.danger,
        onError = Color.White,
        errorContainer = LightPalette.dangerSoft,
        onErrorContainer = LightPalette.danger,
        scrim = LightPalette.scrim,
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

/** Follows Android's light and dark setting unless [dark] says otherwise. */
@Composable
fun DockDoctorTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalDockColors provides if (dark) DarkDockColors else LightDockColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = DockTypography,
            content = content,
        )
    }
}
