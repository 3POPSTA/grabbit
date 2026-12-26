package com.grabbit.downloader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.grabbit.downloader.data.ThemeMode

/** The logo keeps its own red in every theme, so it matches the icon on the phone's home screen. */
val BrandRed = Color(0xFFD6153F)

// Material Color Utilities, spec 2025, tonal spot: primary #6366F1 (chroma 64), tertiary #A3E635 (chroma 56)
internal val LightScheme = lightColorScheme(
    primary = Color(0xFF4C4ECD),
    onPrimary = Color(0xFFFBF7FF),
    primaryContainer = Color(0xFF7478F8),
    onPrimaryContainer = Color(0xFF000000),
    inversePrimary = Color(0xFF8083FF),
    secondary = Color(0xFF5D5D72),
    onSecondary = Color(0xFFFBF7FF),
    secondaryContainer = Color(0xFFE2E0F9),
    onSecondaryContainer = Color(0xFF505064),
    tertiary = Color(0xFF456900),
    onTertiary = Color(0xFFEFFFD1),
    tertiaryContainer = Color(0xFFCCFE82),
    onTertiaryContainer = Color(0xFF406200),
    error = Color(0xFFA8364B),
    onError = Color(0xFFFFF7F7),
    errorContainer = Color(0xFFF97386),
    onErrorContainer = Color(0xFF6E0523),
    background = Color(0xFFFCF8FE),
    onBackground = Color(0xFF32323B),
    surface = Color(0xFFFCF8FE),
    onSurface = Color(0xFF32323B),
    surfaceVariant = Color(0xFFE4E1ED),
    onSurfaceVariant = Color(0xFF5F5E68),
    surfaceTint = Color(0xFF4C4ECD),
    outline = Color(0xFF7B7984),
    outlineVariant = Color(0xFFB3B0BC),
    inverseSurface = Color(0xFF0E0E12),
    inverseOnSurface = Color(0xFF9E9CA2),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFCF8FE),
    surfaceDim = Color(0xFFDBD8E4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2FB),
    surfaceContainer = Color(0xFFF0ECF6),
    surfaceContainerHigh = Color(0xFFEAE7F1),
    surfaceContainerHighest = Color(0xFFE4E1ED),
)

internal val DarkScheme = darkColorScheme(
    primary = Color(0xFFC0C1FF),
    onPrimary = Color(0xFF2A29AD),
    primaryContainer = Color(0xFF3F40C0),
    onPrimaryContainer = Color(0xFFE2E0FF),
    inversePrimary = Color(0xFF4C4ECD),
    secondary = Color(0xFFC6C4DD),
    onSecondary = Color(0xFF3E3E52),
    secondaryContainer = Color(0xFF393A4D),
    onSecondaryContainer = Color(0xFFBEBDD5),
    tertiary = Color(0xFFF1FFD4),
    onTertiary = Color(0xFF456900),
    tertiaryContainer = Color(0xFFCAFB80),
    onTertiaryContainer = Color(0xFF3F6000),
    error = Color(0xFFF97386),
    onError = Color(0xFF490013),
    errorContainer = Color(0xFF871C34),
    onErrorContainer = Color(0xFFFF97A3),
    background = Color(0xFF0E0E12),
    onBackground = Color(0xFFE7E4F0),
    surface = Color(0xFF0E0E12),
    onSurface = Color(0xFFE7E4F0),
    surfaceVariant = Color(0xFF25252E),
    onSurfaceVariant = Color(0xFFACAAB5),
    surfaceTint = Color(0xFFC0C1FF),
    outline = Color(0xFF76747F),
    outlineVariant = Color(0xFF484750),
    inverseSurface = Color(0xFFFCF8FE),
    inverseOnSurface = Color(0xFF55545A),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2B34),
    surfaceDim = Color(0xFF0E0E12),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF131318),
    surfaceContainer = Color(0xFF191920),
    surfaceContainerHigh = Color(0xFF1F1F26),
    surfaceContainerHighest = Color(0xFF25252E),
)

val ColorScheme.isLight: Boolean
    get() = surface.luminance() > 0.5f

/** Dusk and Black are both made from a dark scheme, so they also work with wallpaper colors. */
internal fun ColorScheme.forMode(mode: ThemeMode): ColorScheme = when (mode) {
    ThemeMode.LIGHT, ThemeMode.DARK -> this
    ThemeMode.DUSK -> {
        fun Color.lift(by: Float) = lerp(this, onSurface, by)
        copy(
            background = background.lift(0.07f),
            surface = surface.lift(0.07f),
            surfaceDim = surfaceDim.lift(0.05f),
            surfaceBright = surfaceBright.lift(0.09f),
            surfaceVariant = surfaceVariant.lift(0.08f),
            surfaceContainerLowest = surfaceContainerLowest.lift(0.07f),
            surfaceContainerLow = surfaceContainerLow.lift(0.07f),
            surfaceContainer = surfaceContainer.lift(0.08f),
            surfaceContainerHigh = surfaceContainerHigh.lift(0.08f),
            surfaceContainerHighest = surfaceContainerHighest.lift(0.08f),
        )
    }
    ThemeMode.BLACK -> copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
    )
}
