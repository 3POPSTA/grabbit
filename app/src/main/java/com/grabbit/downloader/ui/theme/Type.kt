package com.grabbit.downloader.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.grabbit.downloader.R

private fun flex(weight: Int) = Font(
    resId = R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Titles, headlines and buttons. */
private val Display = FontFamily(flex(400), flex(500), flex(700), flex(800))

/** Everything that is read rather than glanced at. */
private val Body = FontFamily(
    Font(R.font.public_sans_regular, FontWeight.Normal),
    Font(R.font.public_sans_medium, FontWeight.Medium),
    Font(R.font.public_sans_semibold, FontWeight.SemiBold),
)

private fun style(family: FontFamily, weight: Int, size: Double, line: Int, spacing: Double = 0.0) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = spacing.sp,
)

internal val GrabbitTypography = Typography(
    displayLarge = style(Display, 400, 57.0, 64, -0.25),
    displayMedium = style(Display, 400, 45.0, 52),
    displaySmall = style(Display, 400, 36.0, 44),
    headlineLarge = style(Display, 500, 32.0, 40),
    headlineMedium = style(Display, 500, 28.0, 36),
    headlineSmall = style(Display, 500, 24.0, 32),
    titleLarge = style(Display, 500, 22.0, 28),
    titleMedium = style(Display, 500, 16.0, 22),
    titleSmall = style(Display, 500, 14.0, 20),
    bodyLarge = style(Body, 400, 16.0, 24),
    bodyMedium = style(Body, 400, 14.0, 20),
    bodySmall = style(Body, 400, 12.5, 17),
    labelLarge = style(Display, 500, 15.0, 20),
    labelMedium = style(Display, 500, 12.5, 16),
    labelSmall = style(Display, 500, 12.0, 16),
    displayLargeEmphasized = style(Display, 800, 57.0, 64, -0.5),
    displayMediumEmphasized = style(Display, 800, 45.0, 52, -0.4),
    displaySmallEmphasized = style(Display, 800, 36.0, 44, -0.3),
    headlineLargeEmphasized = style(Display, 800, 32.0, 40, -0.3),
    headlineMediumEmphasized = style(Display, 700, 28.0, 36, -0.2),
    headlineSmallEmphasized = style(Display, 700, 24.0, 32),
    titleLargeEmphasized = style(Display, 700, 20.0, 28),
    titleMediumEmphasized = style(Display, 700, 16.0, 22),
    titleSmallEmphasized = style(Display, 700, 14.0, 20),
    bodyLargeEmphasized = style(Body, 500, 16.0, 24),
    bodyMediumEmphasized = style(Body, 500, 14.0, 20),
    bodySmallEmphasized = style(Body, 500, 12.5, 17),
    labelLargeEmphasized = style(Display, 700, 15.0, 20),
    labelMediumEmphasized = style(Display, 700, 12.5, 16),
    labelSmallEmphasized = style(Display, 700, 12.0, 16),
)

/** Figures of equal width, for numbers that change while they are on screen. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
