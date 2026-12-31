package app.fuellog.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF0E5E5B), onPrimary = Color.White,
    primaryContainer = Color(0xFFBFEDE8), onPrimaryContainer = Color(0xFF00201E),
    secondary = Color(0xFFA35F0A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEBE7), onSecondaryContainer = Color(0xFF00201E),
    tertiary = Color(0xFF3D5A80), onTertiary = Color.White,
    background = Color(0xFFF7F8F6), onBackground = Color(0xFF191C1B),
    surface = Color(0xFFF7F8F6), onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFDAE5E2), onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F4F2),
    surfaceContainer = Color(0xFFEBEFED), surfaceContainerHigh = Color(0xFFE5E9E7),
    surfaceContainerHighest = Color(0xFFDFE4E2),
    outline = Color(0xFF6F7977), outlineVariant = Color(0xFFBEC9C6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FD6CF), onPrimary = Color(0xFF003734),
    primaryContainer = Color(0xFF00504C), onPrimaryContainer = Color(0xFFBFEDE8),
    secondary = Color(0xFFFFB866), onSecondary = Color(0xFF482900),
    secondaryContainer = Color(0xFF1E4744), onSecondaryContainer = Color(0xFFCDEBE7),
    tertiary = Color(0xFFA9C7F0), onTertiary = Color(0xFF0B2F52),
    background = Color(0xFF101413), onBackground = Color(0xFFE0E3E1),
    surface = Color(0xFF101413), onSurface = Color(0xFFE0E3E1),
    surfaceVariant = Color(0xFF3F4947), onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLowest = Color(0xFF0B0F0E), surfaceContainerLow = Color(0xFF191C1B),
    surfaceContainer = Color(0xFF1D2120), surfaceContainerHigh = Color(0xFF272B2A),
    surfaceContainerHighest = Color(0xFF323635),
    outline = Color(0xFF899390), outlineVariant = Color(0xFF3F4947),
)

/**
 * Colours a user can pick for a vehicle, stored as an index. This is a colour-blind-checked
 * categorical palette with separate steps for light and dark surfaces.
 */
private val VehicleColorsLight = listOf(
    Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFFF2A600),
    Color(0xFFEE7FAC), Color(0xFF008A17), Color(0xFF6A4CE2), Color(0xFFEC4647),
)
private val VehicleColorsDark = listOf(
    Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
    Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
)
const val VEHICLE_COLOR_COUNT = 8

@Composable
fun vehicleColor(index: Int): Color =
    (if (isSystemInDarkTheme()) VehicleColorsDark else VehicleColorsLight)[index.mod(VEHICLE_COLOR_COUNT)]

/** Chart series colours (slot 1 blue, slot 2 orange) and recessive chart inks. */
object ChartColors {
    val series1 @Composable get() = vehicleColor(0)
    val series2 @Composable get() = vehicleColor(1)
}

@Composable
fun FuelLogTheme(mode: String = "system", glass: Boolean = true, ambient: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val scheme = if (dark) Dark else Light
    androidx.compose.runtime.CompositionLocalProvider(LocalGlass provides glassTokens(dark, glass, ambient, scheme)) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
    }
}
