package app.fuellog.ui.theme

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Spacing on an 8-point grid. [half] is only for tight text gaps inside a component. */
object Space {
    val half = 4.dp
    val x1 = 8.dp
    val x2 = 16.dp
    val x3 = 24.dp
    val x4 = 32.dp
    val x6 = 48.dp
}

/** Three glass layers: [base] for cards on the background, [raised] for things inside or on top of cards. */
data class GlassTokens(
    val dark: Boolean,
    val background: Color,
    val base: Color,
    val raised: Color,
    val edgeTop: Color,
    val edgeBottom: Color,
    /** Liquid Glass on: translucent panels. */
    val enabled: Boolean = true,
    /** Ambient light on: coloured glow behind screens. */
    val ambient: Boolean = true,
)

val LocalGlass = compositionLocalOf {
    GlassTokens(true, Color(0xFF0A0E0D), Color.White.copy(0.06f), Color.White.copy(0.10f), Color.White.copy(0.18f), Color.White.copy(0.03f))
}

fun glassTokens(
    dark: Boolean, glass: Boolean = true, ambient: Boolean = true,
    scheme: androidx.compose.material3.ColorScheme? = null,
): GlassTokens {
    val t = if (dark) GlassTokens(
        dark = true,
        background = Color(0xFF0A0E0D),
        base = Color.White.copy(alpha = 0.06f),
        raised = Color.White.copy(alpha = 0.10f),
        edgeTop = Color.White.copy(alpha = 0.18f),
        edgeBottom = Color.White.copy(alpha = 0.03f),
    ) else GlassTokens(
        dark = false,
        background = Color(0xFFEEF2F1),
        base = Color.White.copy(alpha = 0.58f),
        raised = Color.White.copy(alpha = 0.78f),
        edgeTop = Color.White,
        edgeBottom = Color(0xFF0E5E5B).copy(alpha = 0.08f),
    )
    if (glass || scheme == null) return t.copy(enabled = glass, ambient = ambient)
    // Liquid Glass off: solid Material surfaces with a plain hairline edge.
    return t.copy(
        enabled = false, ambient = ambient,
        background = if (ambient) t.background else scheme.background,
        base = scheme.surfaceContainerHigh,
        raised = scheme.surfaceContainerHighest,
        edgeTop = scheme.outlineVariant.copy(alpha = 0.5f),
        edgeBottom = scheme.outlineVariant.copy(alpha = 0.5f),
    )
}

val GlassShape = RoundedCornerShape(24.dp)

/** Light catches the top edge of every glass panel; the bottom edge fades out. */
@Composable
fun glassEdge(): BorderStroke {
    val g = LocalGlass.current
    return BorderStroke(1.dp, Brush.verticalGradient(listOf(g.edgeTop, g.edgeBottom)))
}

object GlassDefaults {
    @Composable
    fun colors(container: Color = LocalGlass.current.base): CardColors =
        CardDefaults.cardColors(containerColor = container, contentColor = MaterialTheme.colorScheme.onSurface)
}

/**
 * A frosted panel: translucent fill over the ambient background, a lit top edge, no shadow.
 * Tinted [colors] (warnings, highlights) are made translucent too, so every card reads as glass.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    colors: CardColors = GlassDefaults.colors(),
    raised: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = LocalGlass.current
    val fill = when {
        // Glass off: tints are laid solid over the plain surface.
        !g.enabled -> when {
            raised -> g.raised
            colors.containerColor.alpha < 1f -> colors.containerColor.compositeOver(g.base)
            else -> colors.containerColor
        }
        colors.containerColor.alpha < 1f -> if (raised) g.raised else colors.containerColor
        else -> colors.containerColor.copy(alpha = if (g.dark) 0.32f else 0.62f)
    }
    val c = colors.copy(containerColor = fill)
    val elevation = CardDefaults.cardElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
    if (onClick != null) Card(onClick, modifier, shape = GlassShape, colors = c, elevation = elevation, border = glassEdge(), content = content)
    else Card(modifier, shape = GlassShape, colors = c, elevation = elevation, border = glassEdge(), content = content)
}

/** The colour the ambient light takes: the selected vehicle's, set by the home screen. */
object AmbientLight {
    var accent by mutableStateOf<Color?>(null)
}

/**
 * Soft light behind everything: a glow in the vehicle's colour from the top left, the brand teal
 * from the bottom right, a faint warm one in between. Drawn once per frame size, no blur needed.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val scheme = MaterialTheme.colorScheme
    val accent by animateColorAsState(AmbientLight.accent ?: scheme.primary, tween(900), label = "ambient")
    val strength = if (g.dark) 1f else 0.7f
    Canvas(modifier.fillMaxSize()) {
        drawRect(g.background)
        if (!g.ambient) return@Canvas
        val w = size.width; val h = size.height
        fun glow(c: Color, alpha: Float, at: Offset, r: Float) = drawCircle(
            Brush.radialGradient(listOf(c.copy(alpha = alpha * strength), Color.Transparent), center = at, radius = r),
            radius = r, center = at,
        )
        glow(accent, 0.42f, Offset(w * 0.05f, h * 0.02f), w * 1.05f)
        glow(scheme.secondary, 0.14f, Offset(w * 1.0f, h * 0.42f), w * 0.8f)
        glow(scheme.primary, 0.30f, Offset(w * 0.75f, h * 1.02f), w * 1.0f)
    }
}

/** A secondary action: glass instead of an outline, so the one filled button on a screen leads. */
@Composable
fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.material3.ButtonDefaults.ContentPadding, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick, modifier = modifier, enabled = enabled, border = glassEdge(), contentPadding = contentPadding,
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = LocalGlass.current.base),
        content = content,
    )
}

/** Input fields sit one glass layer above the card or background they're on. */
@Composable
fun glassFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = LocalGlass.current.base,
    focusedContainerColor = LocalGlass.current.raised,
    disabledContainerColor = LocalGlass.current.base,
    errorContainerColor = LocalGlass.current.base,
    unfocusedBorderColor = if (LocalGlass.current.dark) LocalGlass.current.edgeTop else MaterialTheme.colorScheme.outlineVariant,
)
