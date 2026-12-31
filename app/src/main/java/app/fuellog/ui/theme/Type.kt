package app.fuellog.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Exactly four font sizes. Every Material text style maps to one of them; weight and colour,
 * not size, separate the styles that share a size.
 *  - [Caption] 12 sp: labels, supporting text, chart axes
 *  - [Body]    16 sp: body text, list titles, buttons
 *  - [Title]   22 sp: screen titles, tile values, section numbers
 *  - [Hero]    34 sp: the one number a screen is about
 */
object TypeScale {
    val Caption = 12.sp
    val Body = 16.sp
    val Title = 22.sp
    val Hero = 34.sp
}

private fun style(size: androidx.compose.ui.unit.TextUnit, weight: FontWeight, line: Float, track: Float = 0f) =
    TextStyle(fontSize = size, fontWeight = weight, lineHeight = size * line, letterSpacing = track.em)

val AppTypography = Typography(
    displayLarge = style(TypeScale.Hero, FontWeight.SemiBold, 1.15f, -0.02f),
    displayMedium = style(TypeScale.Hero, FontWeight.SemiBold, 1.15f, -0.02f),
    displaySmall = style(TypeScale.Hero, FontWeight.SemiBold, 1.15f, -0.02f),
    headlineLarge = style(TypeScale.Hero, FontWeight.SemiBold, 1.15f, -0.02f),
    headlineMedium = style(TypeScale.Hero, FontWeight.SemiBold, 1.15f, -0.02f),
    headlineSmall = style(TypeScale.Title, FontWeight.SemiBold, 1.25f, -0.01f),
    titleLarge = style(TypeScale.Title, FontWeight.SemiBold, 1.25f, -0.01f),
    titleMedium = style(TypeScale.Body, FontWeight.SemiBold, 1.4f),
    titleSmall = style(TypeScale.Body, FontWeight.Medium, 1.4f),
    bodyLarge = style(TypeScale.Body, FontWeight.Normal, 1.5f),
    bodyMedium = style(TypeScale.Body, FontWeight.Normal, 1.5f),
    bodySmall = style(TypeScale.Caption, FontWeight.Normal, 1.4f, 0.01f),
    labelLarge = style(TypeScale.Body, FontWeight.Medium, 1.4f),
    labelMedium = style(TypeScale.Caption, FontWeight.Medium, 1.35f, 0.02f),
    labelSmall = style(TypeScale.Caption, FontWeight.Medium, 1.35f, 0.02f),
)
