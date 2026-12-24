package app.fuellog.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import app.fuellog.R
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.text.DecimalFormat
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Round axis ticks (steps of 1, 2, 2.5 or 5 × 10^n) covering [min, max]. */
fun niceTicks(min: Double, max: Double, count: Int = 4): List<Double> {
    val lo = if (max > min) min else min - 1
    val hi = if (max > min) max else max + 1
    val raw = (hi - lo) / count
    val mag = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw - 1e-12 }
    val start = floor(lo / step) * step
    val end = ceil(hi / step) * step
    val out = mutableListOf<Double>()
    var v = start
    while (v <= end + step / 2) { out += v; v += step }
    return out
}

private fun tickLabel(v: Double, step: Double): String = when {
    abs(v) >= 10_000 -> DecimalFormat("#,##0.#K").format(v / 1000)
    step < 1 -> DecimalFormat("0.#").format(v)
    else -> DecimalFormat("#,##0").format(v)
}

private class ChartInk(
    val grid: Color,
    val axisText: TextStyle,
    val surface: Color,
    val reference: Color,
    val tipBg: Color,
    val tipText: TextStyle,
)

@Composable
private fun chartInk(surface: Color): ChartInk {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    return ChartInk(
        grid = c.outlineVariant.copy(alpha = 0.6f),
        axisText = t.labelSmall.copy(color = c.onSurfaceVariant),
        surface = surface,
        reference = c.onSurfaceVariant,
        tipBg = c.inverseSurface,
        tipText = t.labelMedium.copy(color = c.inverseOnSurface),
    )
}

/** Card that holds one chart, with an optional legend and a table view of the same data. */
@Composable
fun ChartCard(
    title: String,
    subtitle: String?,
    table: List<Pair<String, String>>,
    legend: (@Composable () -> Unit)? = null,
    chart: @Composable () -> Unit,
) {
    var showTable by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    subtitle?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { showTable = !showTable }, modifier = Modifier.height(48.dp)) { Text(stringResource(if (showTable) R.string.action_chart else R.string.action_table)) }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.padding(end = 8.dp)) {
                if (showTable) {
                    Column {
                        table.forEachIndexed { i, (k, v) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(k, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(v, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (i < table.lastIndex) HorizontalDivider()
                        }
                    }
                } else {
                    Column {
                        legend?.let { it(); Spacer(Modifier.height(8.dp)) }
                        chart()
                    }
                }
            }
        }
    }
}

@Composable
fun LegendItem(color: Color, label: String, dot: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (dot) ColorDot(color, 8) else Canvas(Modifier.width(16.dp).height(8.dp)) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), StrokeCap.Round)
        }
        Spacer(Modifier.size(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Legend(vararg items: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { items.forEach { it() } }
}

data class TimePoint(val time: Long, val value: Double)

/**
 * Time-series chart: an optional 2px line plus optional dots, an optional dashed reference line,
 * and tap-to-inspect. One y-axis.
 */
@Composable
fun TimeChart(
    line: List<TimePoint>,
    dots: List<TimePoint>,
    lineColor: Color,
    dotColor: Color,
    reference: Double?,
    referenceLabel: String?,
    tip: (TimePoint, isDot: Boolean) -> String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val ink = chartInk(MaterialTheme.colorScheme.surfaceContainerLow)
    val measurer = rememberTextMeasurer()
    var selected by remember(line, dots) { mutableStateOf<Pair<TimePoint, Boolean>?>(null) }
    val all = line + dots
    if (all.isEmpty()) return

    val values = all.map { it.value } + listOfNotNull(reference)
    val spread = (values.max() - values.min()).coerceAtLeast(values.max() * 0.05)
    val ticks = niceTicks(values.min() - spread * 0.1, values.max() + spread * 0.1)
    val step = ticks[1] - ticks[0]
    val tMin = all.minOf { it.time }.toDouble()
    val tMax = all.maxOf { it.time }.toDouble().let { if (it == tMin) tMin + DAY_MS else it }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(200.dp)
            .semantics { contentDescription = description }
            .pointerInput(line, dots) {
                detectTapGestures { tap ->
                    val g = geometry(size.width.toFloat(), size.height.toFloat(), ticks, step, measurer, ink)
                    fun pos(p: TimePoint) = Offset(
                        g.left + ((p.time - tMin) / (tMax - tMin)).toFloat() * g.width,
                        g.yFor(p.value),
                    )
                    val candidates = line.map { it to false } + dots.map { it to true }
                    val nearest = candidates.minByOrNull { (p, _) -> (pos(p) - tap).getDistance() }
                    selected = if (nearest == selected) null else nearest
                }
            },
    ) {
        val g = geometry(size.width, size.height, ticks, step, measurer, ink)
        fun x(t: Long) = g.left + ((t - tMin) / (tMax - tMin)).toFloat() * g.width
        drawGridAndYAxis(g, ticks, step, measurer, ink)

        // X labels: first and last date.
        val first = measurer.measure(Fmt.axisDate(tMin.toLong()), ink.axisText)
        drawText(first, topLeft = Offset(g.left, g.bottom + 4.dp.toPx()))
        if (tMax.toLong() != tMin.toLong()) {
            val last = measurer.measure(Fmt.axisDate(tMax.toLong()), ink.axisText)
            drawText(last, topLeft = Offset(g.right - last.size.width, g.bottom + 4.dp.toPx()))
        }

        reference?.let { r ->
            val y = g.yFor(r)
            drawLine(
                ink.reference, Offset(g.left, y), Offset(g.right, y), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
        }

        if (line.size >= 2) {
            val path = Path()
            line.sortedBy { it.time }.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(x(p.time), g.yFor(p.value)) else path.lineTo(x(p.time), g.yFor(p.value))
            }
            drawPath(path, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else line.firstOrNull()?.let { drawDot(Offset(x(it.time), g.yFor(it.value)), lineColor, ink.surface) }
        dots.forEach { drawDot(Offset(x(it.time), g.yFor(it.value)), dotColor, ink.surface) }

        // Reference label goes on top of the data so lines never cross it.
        if (reference != null && referenceLabel != null) {
            val y = g.yFor(reference)
            val m = measurer.measure(referenceLabel, ink.axisText)
            val pad = 4.dp.toPx()
            val at = Offset(g.right - m.size.width - pad, y - m.size.height - 3.dp.toPx())
            drawRoundRect(ink.surface, Offset(at.x - pad, at.y - 1.dp.toPx()), Size(m.size.width + pad * 2, m.size.height + 2.dp.toPx()), CornerRadius(4.dp.toPx()))
            drawText(m, topLeft = at)
        }

        selected?.let { (p, isDot) ->
            val at = Offset(x(p.time), g.yFor(p.value))
            drawLine(ink.reference, Offset(at.x, g.top), Offset(at.x, g.bottom), 1.dp.toPx())
            drawDot(at, if (isDot) dotColor else lineColor, ink.surface, big = true)
            drawTip(tip(p, isDot), at, g, measurer, ink)
        }
    }
}

/** Column chart from zero, 24dp max bar width, 4dp rounded tops, tap to inspect. Labels the last bar. */
@Composable
fun ColumnChart(
    labels: List<String>,
    values: List<Double>,
    color: Color,
    /** Optional second series stacked on top of [values], separated by a 2dp surface gap. */
    stacked: List<Double>? = null,
    stackedColor: Color = color,
    valueLabel: (Double) -> String,
    tip: (Int) -> String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val ink = chartInk(MaterialTheme.colorScheme.surfaceContainerLow)
    val measurer = rememberTextMeasurer()
    var selected by remember(values, stacked) { mutableStateOf<Int?>(null) }
    if (values.isEmpty()) return
    val totals = values.indices.map { values[it] + (stacked?.getOrNull(it) ?: 0.0) }
    val ticks = niceTicks(0.0, totals.max().coerceAtLeast(1.0) * 1.15)
    val step = ticks[1] - ticks[0]

    Canvas(
        modifier
            .fillMaxWidth()
            .height(200.dp)
            .semantics { contentDescription = description }
            .pointerInput(values) {
                detectTapGestures { tap ->
                    val g = geometry(size.width.toFloat(), size.height.toFloat(), ticks, step, measurer, ink)
                    val slot = g.width / values.size
                    val i = ((tap.x - g.left) / slot).toInt()
                    selected = if (i in values.indices && i != selected) i else null
                }
            },
    ) {
        val g = geometry(size.width, size.height, ticks, step, measurer, ink)
        drawGridAndYAxis(g, ticks, step, measurer, ink)
        val slot = g.width / values.size
        val barW = minOf(24.dp.toPx(), slot * 0.6f)
        val radius = 4.dp.toPx()

        // Thin out x labels so they never overlap.
        val widest = labels.maxOf { measurer.measure(it, ink.axisText).size.width }
        val every = ceil((widest + 8.dp.toPx()) / slot).toInt().coerceAtLeast(1)

        val gap = 2.dp.toPx()
        fun segment(cx: Float, top: Float, bottom: Float, rounded: Boolean, c: Color) {
            if (bottom - top < 0.5f) return
            val rect = androidx.compose.ui.geometry.Rect(cx - barW / 2, top, cx + barW / 2, bottom)
            val r = if (rounded) CornerRadius(minOf(radius, (bottom - top) / 2)) else CornerRadius.Zero
            drawPath(Path().apply { addRoundRect(RoundRect(rect, r, r, CornerRadius.Zero, CornerRadius.Zero)) }, c)
        }
        values.forEachIndexed { i, v ->
            val cx = g.left + slot * i + slot / 2
            val dim = selected != null && selected != i
            val top2 = stacked?.getOrNull(i)?.takeIf { it > 0 }
            if (v > 0) segment(cx, g.yFor(v), g.bottom, rounded = top2 == null, if (dim) color.copy(alpha = 0.45f) else color)
            if (top2 != null) {
                val base = if (v > 0) g.yFor(v) - gap else g.bottom
                segment(cx, g.yFor(v + top2), base, rounded = true, if (dim) stackedColor.copy(alpha = 0.45f) else stackedColor)
            }
            if ((values.lastIndex - i) % every == 0) {
                val m = measurer.measure(labels[i], ink.axisText)
                drawText(m, topLeft = Offset(cx - m.size.width / 2, g.bottom + 4.dp.toPx()))
            }
        }
        // Selective direct label: the latest value only (when nothing is selected).
        if (selected == null) {
            val i = values.lastIndex
            val m = measurer.measure(valueLabel(totals[i]), ink.axisText)
            val cx = g.left + slot * i + slot / 2
            drawText(m, topLeft = Offset((cx - m.size.width / 2).coerceAtMost(g.right - m.size.width), g.yFor(totals[i]) - m.size.height - 2.dp.toPx()))
        }
        selected?.let { i ->
            val cx = g.left + slot * i + slot / 2
            drawTip(tip(i), Offset(cx, g.yFor(totals[i])), g, measurer, ink)
        }
    }
}

private class Geometry(val left: Float, val top: Float, val right: Float, val bottom: Float, val yMin: Double, val yMax: Double) {
    val width get() = right - left
    fun yFor(v: Double): Float = bottom - ((v - yMin) / (yMax - yMin)).toFloat() * (bottom - top)
}

private fun androidx.compose.ui.unit.Density.geometry(
    w: Float, h: Float, ticks: List<Double>, step: Double, measurer: TextMeasurer, ink: ChartInk,
): Geometry {
    val labelW = ticks.maxOf { measurer.measure(tickLabel(it, step), ink.axisText).size.width }
    val labelH = measurer.measure("0", ink.axisText).size.height
    return Geometry(
        left = labelW + 8.dp.toPx(),
        top = labelH / 2f + 4.dp.toPx(),
        right = w - 4.dp.toPx(),
        bottom = h - labelH - 6.dp.toPx(),
        yMin = ticks.first(), yMax = ticks.last(),
    )
}

private fun DrawScope.drawGridAndYAxis(g: Geometry, ticks: List<Double>, step: Double, measurer: TextMeasurer, ink: ChartInk) {
    ticks.forEach { t ->
        val y = g.yFor(t)
        drawLine(ink.grid, Offset(g.left, y), Offset(g.right, y), 1f)
        val m = measurer.measure(tickLabel(t, step), ink.axisText)
        drawText(m, topLeft = Offset(g.left - m.size.width - 6.dp.toPx(), y - m.size.height / 2))
    }
}

private fun DrawScope.drawDot(at: Offset, color: Color, surface: Color, big: Boolean = false) {
    val r = if (big) 6.dp.toPx() else 4.dp.toPx()
    drawCircle(surface, r + 2.dp.toPx(), at)
    drawCircle(color, r, at)
}

private fun DrawScope.drawTip(text: String, at: Offset, g: Geometry, measurer: TextMeasurer, ink: ChartInk) {
    val m = measurer.measure(text, ink.tipText)
    val pad = 8.dp.toPx()
    val w = m.size.width + pad * 2
    val h = m.size.height + pad * 2
    val x = (at.x - w / 2).coerceIn(0f, size.width - w)
    val above = at.y - h - 10.dp.toPx()
    val y = if (above >= 0f) above else (at.y + 10.dp.toPx()).coerceAtMost(size.height - h)
    drawRoundRect(ink.tipBg, Offset(x, y), Size(w, h), CornerRadius(6.dp.toPx()))
    drawText(m, topLeft = Offset(x + pad, y + pad))
}

private const val DAY_MS = 86_400_000.0
