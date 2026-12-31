package app.fuellog.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.layout.positionInParent
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.fuellog.ui.theme.LocalGlass
import app.fuellog.ui.theme.glassEdge

// ---------------- Haptics ----------------

/**
 * Haptic detents: one firm tick when something meaningful settles (a vehicle chosen, a range picked,
 * a swipe crossing the delete point, a tile moved), confirm on save, reject when a save is refused.
 * Never on typing, ticking boxes or picking options in a form. The phone's own haptics setting applies.
 */
class Haptics(private val view: View) {
    fun detent() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
        else HapticFeedbackConstants.CLOCK_TICK,
    )
    fun confirm() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
    )
    fun reject() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
    )
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

// ---------------- Number roll ----------------

private fun numericValue(s: String): Double? =
    s.filter { it.isDigit() || it == '.' }.trimEnd('.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()

/**
 * Text whose digits roll when it changes: only the digits that differ move, up when the number grew
 * and down when it shrank. Letters, symbols and unchanged digits stay still. Digits are tabular so
 * nothing shifts sideways. Screen readers get the whole text at once.
 */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    var last by remember { mutableStateOf(text) }
    val up = remember(text) { (numericValue(text) ?: 0.0) >= (numericValue(last) ?: 0.0) }
    SideEffect { last = text }
    val tabular = style.copy(fontFeatureSettings = "tnum")
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        text.forEachIndexed { i, c ->
            // Keyed by place from the right, so units, tens, hundreds keep their slot as the length changes.
            key(text.length - 1 - i) { RollingChar(c, up, tabular, color) }
        }
    }
}

@Composable
private fun RollingChar(c: Char, up: Boolean, style: TextStyle, color: Color) {
    var shown by remember { mutableStateOf(c) }
    var previous by remember { mutableStateOf<Char?>(null) }
    var dir by remember { mutableStateOf(1) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(c) {
        if (c == shown) return@LaunchedEffect
        if (c.isDigit() && shown.isDigit()) {
            previous = shown; dir = if (up) 1 else -1; shown = c
            progress.snapTo(0f)
            progress.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
            previous = null
        } else { previous = null; shown = c; progress.snapTo(1f) }
    }
    Box(Modifier.clipToBounds()) {
        // The new digit decides the width; the old one slides out over it.
        Text(
            shown.toString(), style = style, color = color, maxLines = 1, softWrap = false,
            modifier = Modifier.graphicsLayer {
                translationY = (1f - progress.value) * size.height * dir
                alpha = if (previous == null) 1f else progress.value.coerceIn(0f, 1f)
            },
        )
        previous?.let { p ->
            Text(
                p.toString(), style = style, color = color, maxLines = 1, softWrap = false,
                modifier = Modifier.graphicsLayer {
                    translationY = -progress.value * size.height * dir
                    alpha = (1f - progress.value).coerceIn(0f, 1f)
                },
            )
        }
    }
}

// ---------------- Gliding pill tabs ----------------

/**
 * A glass capsule of options with one lit pill that glides to the chosen option. The pill takes
 * that option's [colorOf]. Lands with a haptic detent. Scrolls when options don't fit.
 */
@Composable
fun <T> GlidePills(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    colorOf: (T) -> Color? = { null },
    leading: (@Composable (T) -> Unit)? = null,
    itemHeight: Dp = 48.dp,
    /** Equal-width options across the full width (a segmented control) instead of a scrolling row. */
    fillWidth: Boolean = false,
    /** Off for choices inside a form, where a tick on every pick would be noise. */
    haptic: Boolean = true,
) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val places = remember { mutableStateMapOf<Int, Pair<Dp, Dp>>() }
    val index = options.indexOf(selected).coerceAtLeast(0)
    val target = places[index]
    val springSpec = spring<Dp>(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)
    val x by animateDpAsState(target?.first ?: 0.dp, springSpec, label = "pillX")
    val w by animateDpAsState(target?.second ?: 0.dp, springSpec, label = "pillW")
    val tint = colorOf(selected) ?: MaterialTheme.colorScheme.primary
    val pill by animateColorAsState(tint, tween(300), label = "pillColor")
    val scroll = rememberScrollState()
    LaunchedEffect(index, target) {
        target?.let { (left, width) ->
            with(density) {
                val l = left.roundToPx(); val r = (left + width).roundToPx()
                if (l < scroll.value) scroll.animateScrollTo(l)
                else if (r > scroll.value + scroll.viewportSize) scroll.animateScrollTo(r - scroll.viewportSize)
            }
        }
    }
    val g = LocalGlass.current
    Box(
        modifier
            .clip(CircleShape)
            .background(g.base, CircleShape)
            .border(glassEdge(), CircleShape)
            .then(if (fillWidth) Modifier else Modifier.horizontalScroll(scroll))
            .padding(4.dp),
    ) {
        if (target != null) {
            Box(
                Modifier
                    .offset { IntOffset(x.roundToPx(), 0) }
                    .width(w).height(itemHeight)
                    .background(pill.copy(alpha = if (g.dark) 0.30f else 0.22f), CircleShape)
                    .border(1.dp, pill.copy(alpha = 0.55f), CircleShape),
            )
        }
        Row(if (fillWidth) Modifier.fillMaxWidth() else Modifier, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            options.forEachIndexed { i, o ->
                val isSel = i == index
                Row(
                    (if (fillWidth) Modifier.weight(1f) else Modifier)
                        .height(itemHeight)
                        .onPlaced { c ->
                            with(density) { places[i] = c.positionInParent().x.toDp() to c.size.width.toDp() }
                        }
                        .clip(CircleShape)
                        .clickable { if (!isSel) { if (haptic) haptics.detent(); onSelect(o) } }
                        .semantics { role = Role.Tab; this.selected = isSel }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    leading?.let { it(o); Spacer(Modifier.size(8.dp)) }
                    Text(
                        label(o),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// ---------------- Hold to confirm ----------------

enum class HoldTone { Primary, Danger, Glass }

/**
 * For changes that deserve a moment's thought: editing saved history, deleting, archiving,
 * restoring, resetting. A fill sweeps across while held (about a second); letting go early drains
 * it back and nothing happens. A plain tap only shows "Hold to confirm". Completes with a confirm
 * haptic. Screen readers get an ordinary click action, since holding is hard with TalkBack.
 */
@Composable
fun HoldToConfirm(
    label: String,
    /** Return false to refuse (a form with errors): that gives a reject haptic instead. */
    onConfirm: () -> Any?,
    modifier: Modifier = Modifier,
    tone: HoldTone = HoldTone.Primary,
    enabled: Boolean = true,
    holdMillis: Int = 900,
) {
    val haptics = rememberHaptics()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var hint by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val g = LocalGlass.current
    val (container, content, fill) = when (tone) {
        HoldTone.Primary -> Triple(scheme.primary, scheme.onPrimary, scheme.onPrimary.copy(alpha = 0.22f))
        HoldTone.Danger -> Triple(scheme.errorContainer, scheme.onErrorContainer, scheme.error.copy(alpha = 0.35f))
        HoldTone.Glass -> Triple(g.base, scheme.primary, scheme.primary.copy(alpha = 0.22f))
    }
    val holdHint = androidx.compose.ui.res.stringResource(app.fuellog.R.string.hold_to_confirm)
    val keepHolding = androidx.compose.ui.res.stringResource(app.fuellog.R.string.hold_keep)
    LaunchedEffect(hint) { if (hint) { kotlinx.coroutines.delay(1600); hint = false } }
    Box(
        modifier
            .height(56.dp)
            .clip(CircleShape)
            .background(if (enabled) container else scheme.onSurface.copy(alpha = 0.12f), CircleShape)
            .then(if (tone == HoldTone.Glass) Modifier.border(glassEdge(), CircleShape) else Modifier)
            .semantics {
                role = Role.Button
                if (!enabled) disabled()
                onClick(label) { if (enabled) { if (onConfirm() == false) haptics.reject() else haptics.confirm() }; enabled }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        progress.animateTo(1f, tween(((1f - progress.value) * holdMillis).toInt(), easing = androidx.compose.animation.core.LinearEasing))
                        if (onConfirm() == false) haptics.reject() else haptics.confirm()
                        progress.snapTo(0f)
                    }
                    val released = tryAwaitRelease()
                    if (job.isActive) {
                        job.cancel()
                        if (released && progress.value < 0.15f) { hint = true; haptics.detent() }
                        scope.launch { progress.animateTo(0f, tween(250)) }
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        // The fill grows from the start edge as the hold builds.
        Box(
            Modifier.matchParentSize().drawBehind {
                val w = size.width * progress.value
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else 0f
                drawRect(fill, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
            },
        )
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) content else scheme.onSurface.copy(alpha = 0.38f), maxLines = 1)
            Text(
                if (progress.value > 0.05f) keepHolding else holdHint,
                style = MaterialTheme.typography.labelSmall,
                color = (if (enabled) content else scheme.onSurface).copy(alpha = if (hint) 1f else 0.7f),
                fontWeight = if (hint) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}
