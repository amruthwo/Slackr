// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.slackr.ThemeMode
import io.github.amruthwo.slackr.core.Brand
import io.github.amruthwo.slackr.core.ProfileColor

/** The four icon colors, straight from gradle.properties. */
object BrandColors {
    val Blue = Color(Brand.BLUE)
    val Green = Color(Brand.GREEN)
    val Red = Color(Brand.RED)
    val Yellow = Color(Brand.YELLOW)
    val Slate = Color(0xFF8A9BA8)
    val Sand = Color(0xFFC8B68E)
}

/**
 * Each brand color has one job. These are tuned per theme to pass WCAG AA as text on the
 * background: blue = primary (in the color scheme), green = live/in sync, red = moderator/destructive/errors,
 * yellow = mentions/unread/highlights.
 */
@Immutable
data class Semantic(
    val live: Color,
    val mod: Color,
    val highlight: Color,
    val highlightContainer: Color,
    val onHighlightContainer: Color,
    val dark: Boolean,
)

private val LightSemantic =
    Semantic(Color(0xFF1B7F55), Color(0xFFB3164C), Color(0xFF7A5600), Color(0xFFFFE7A8), Color(0xFF3D2B00), false)

val LocalSemantic = staticCompositionLocalOf { LightSemantic }
private val DarkSemantic = Semantic(
    Color(0xFF5FD3A0), Color(0xFFFF8AA8), Color(0xFFF5C752), Color(0xFF4A3A00), Color(0xFFFFE7A8), true,
)

// Neutral, low-chroma surfaces seeded by the brand blue; blue itself only for primary actions.
private val Light = lightColorScheme(
    primary = Color(0xFF00658B), onPrimary = Color.White,
    primaryContainer = Color(0xFFB8E6FF), onPrimaryContainer = Color(0xFF001E2C),
    inversePrimary = Color(0xFF7FD0FF),
    secondary = Color(0xFF1B6B4A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFB4F0D2), onSecondaryContainer = Color(0xFF002114),
    tertiary = Color(0xFF7A5600), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE08F), onTertiaryContainer = Color(0xFF261A00),
    error = Color(0xFFB3164C), onError = Color.White,
    errorContainer = Color(0xFFFFD9DF), onErrorContainer = Color(0xFF3F0016),
    background = Color(0xFFF6FAFE), onBackground = Color(0xFF171C1F),
    surface = Color(0xFFF6FAFE), onSurface = Color(0xFF171C1F),
    surfaceVariant = Color(0xFFDCE3E9), onSurfaceVariant = Color(0xFF40484C),
    surfaceTint = Color(0xFF00658B),
    inverseSurface = Color(0xFF2C3134), inverseOnSurface = Color(0xFFEDF1F5),
    outline = Color(0xFF71787D), outlineVariant = Color(0xFFC0C7CD), scrim = Color.Black,
    surfaceBright = Color(0xFFF6FAFE), surfaceDim = Color(0xFFD6DADE),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F4F8),
    surfaceContainer = Color(0xFFEAEEF2), surfaceContainerHigh = Color(0xFFE4E9EC),
    surfaceContainerHighest = Color(0xFFDFE3E7),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FD0FF), onPrimary = Color(0xFF00344A),
    primaryContainer = Color(0xFF004C69), onPrimaryContainer = Color(0xFFC4E7FF),
    inversePrimary = Color(0xFF00658B),
    secondary = Color(0xFF8FD8B4), onSecondary = Color(0xFF003824),
    secondaryContainer = Color(0xFF0E5236), onSecondaryContainer = Color(0xFFB4F0D2),
    tertiary = Color(0xFFF5C752), onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4100), onTertiaryContainer = Color(0xFFFFE08F),
    error = Color(0xFFFF8AA8), onError = Color(0xFF5C0026),
    errorContainer = Color(0xFF8A0F3A), onErrorContainer = Color(0xFFFFD9DF),
    background = Color(0xFF0F1417), onBackground = Color(0xFFDFE3E7),
    surface = Color(0xFF0F1417), onSurface = Color(0xFFDFE3E7),
    surfaceVariant = Color(0xFF40484C), onSurfaceVariant = Color(0xFFC0C7CD),
    surfaceTint = Color(0xFF7FD0FF),
    inverseSurface = Color(0xFFDFE3E7), inverseOnSurface = Color(0xFF2C3134),
    outline = Color(0xFF8A9297), outlineVariant = Color(0xFF40484C), scrim = Color.Black,
    surfaceBright = Color(0xFF353A3D), surfaceDim = Color(0xFF0F1417),
    surfaceContainerLowest = Color(0xFF0A0F12), surfaceContainerLow = Color(0xFF171C1F),
    surfaceContainer = Color(0xFF1B2023), surfaceContainerHigh = Color(0xFF262B2E),
    surfaceContainerHighest = Color(0xFF303539),
)

// A notch smaller than Material's defaults: denser, more grown-up on phones.
private val base = Typography()
/** The brand's display face (Lilita One, OFL), shared with the games: headlines and big titles. */
val ShowFont = androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(io.github.amruthwo.slackr.R.font.lilita_one))
private fun TextStyle.show() = copy(fontFamily = ShowFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal, letterSpacing = 0.3.sp)
private val SlackrType = Typography(
    displayLarge = base.displayLarge.copy(fontSize = 48.sp, lineHeight = 56.sp).show(),
    displayMedium = base.displayMedium.copy(fontSize = 40.sp, lineHeight = 48.sp).show(),
    displaySmall = base.displaySmall.copy(fontSize = 32.sp, lineHeight = 40.sp).show(),
    headlineLarge = base.headlineLarge.copy(fontSize = 28.sp, lineHeight = 36.sp).show(),
    headlineMedium = base.headlineMedium.copy(fontSize = 25.sp, lineHeight = 32.sp).show(),
    headlineSmall = base.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp).show(),
    titleLarge = base.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp).show(),
    titleMedium = base.titleMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
    titleSmall = base.titleSmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = base.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = base.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = base.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = base.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
)

@Composable
fun SlackrTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalSemantic provides if (dark) DarkSemantic else LightSemantic) {
        MaterialExpressiveTheme(
            colorScheme = if (dark) Dark else Light,
            typography = SlackrType,
            // Rounder everything: cards, sheets and dialogs.
            shapes = androidx.compose.material3.Shapes(
                extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                large = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(36.dp),
            ),
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}

/** A profile color as an avatar background: softened in light theme, a little deeper in dark. */
fun ProfileColor.avatarColor(dark: Boolean): Color {
    val c = when (this) {
        ProfileColor.BLUE -> BrandColors.Blue
        ProfileColor.GREEN -> BrandColors.Green
        ProfileColor.RED -> BrandColors.Red
        ProfileColor.YELLOW -> BrandColors.Yellow
        ProfileColor.SLATE -> BrandColors.Slate
        ProfileColor.SAND -> BrandColors.Sand
    }
    return if (dark) lerp(c, Color.Black, 0.25f) else lerp(c, Color.White, 0.45f)
}
