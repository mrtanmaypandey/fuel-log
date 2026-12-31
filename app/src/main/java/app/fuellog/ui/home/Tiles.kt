package app.fuellog.ui.home

import app.fuellog.ui.theme.GlassCard
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.fuellog.R
import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.Vehicle
import app.fuellog.domain.DueStatus
import app.fuellog.domain.FuelLeftEstimate
import app.fuellog.domain.VehicleStats
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.reminders.DocumentItem
import app.fuellog.ui.reminders.PartItem
import app.fuellog.ui.reminders.ReminderItem
import app.fuellog.ui.reminders.StatusColors
import app.fuellog.ui.reminders.StatusLabel
import app.fuellog.ui.reminders.ageText
import app.fuellog.ui.reminders.partLifeText
import app.fuellog.ui.reminders.partName
import app.fuellog.ui.reminders.reminderDueText
import app.fuellog.ui.reminders.warrantyText
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

/** Everything the tiles read, for one vehicle. */
data class TileData(
    val vehicle: Vehicle,
    val entries: List<FuelEntry>, // newest first
    val expenses: List<Expense>,
    val stats: VehicleStats?,
    val fuelLeft: FuelLeftEstimate?,
    val reminders: List<ReminderItem>,
    val documents: List<DocumentItem>,
    val parts: List<PartItem>,
    val currency: String,
    val color: Color,
)

data class TileActions(
    val onDashboard: () -> Unit,
    val onReminders: () -> Unit,
    val onHistory: () -> Unit,
    val onUpdateOdometer: () -> Unit,
)

@Composable
fun TileGrid(slots: List<TileSlot>, d: TileData, a: TileActions) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HomeLayout.rows(slots).forEach { row ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { s -> Tile(s, d, a, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1 && !row[0].full) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Tile(slot: TileSlot, d: TileData, a: TileActions, modifier: Modifier) {
    when (slot.tile) {
        HomeTile.FUEL_LEFT -> FuelLeftTile(d, slot.full, a, modifier)
        HomeTile.MILEAGE -> MileageTile(d, a, modifier)
        HomeTile.MONTH_SPEND -> SpendTile(d, a, modifier)
        HomeTile.NEXT_REFUEL -> NextRefuelTile(d, a, modifier)
        HomeTile.COST_PER_KM -> CostTile(d, a, modifier)
        HomeTile.SERVICE -> ServiceTile(d, a, modifier)
        HomeTile.DOCUMENTS -> DocumentsTile(d, a, modifier)
        HomeTile.PARTS -> PartsTile(d, a, modifier)
        HomeTile.PRICE -> PriceTile(d, a, modifier)
    }
}

@Composable
private fun TileCard(
    title: String, onClick: () -> Unit, modifier: Modifier, hero: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The hero tile is lit by the vehicle's colour; the rest stay neutral glass so it leads.
    GlassCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = 128.dp),
        colors = if (hero != null) app.fuellog.ui.theme.GlassDefaults.colors(hero.copy(alpha = if (app.fuellog.ui.theme.LocalGlass.current.dark) 0.16f else 0.14f))
        else app.fuellog.ui.theme.GlassDefaults.colors(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Big(text: String) =
    app.fuellog.ui.common.RollingText(text, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))

@Composable
private fun Sub(text: String, lines: Int = 2) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun ColumnScope.Push() = Spacer(Modifier.weight(1f).heightIn(min = 8.dp))

// ---------------- Tiles ----------------

@Composable
private fun FuelLeftTile(d: TileData, full: Boolean, a: TileActions, modifier: Modifier) {
    val est = d.fuelLeft
    TileCard(stringResource(R.string.tile_fuel_left), a.onUpdateOdometer, modifier, hero = if (full) d.color else null) {
        if (est == null) {
            Big("—")
            Sub(stringResource(if (d.vehicle.isDual) R.string.tile_fuel_left_dual else R.string.tile_fuel_left_empty), lines = 3)
            return@TileCard
        }
        val low = d.vehicle.reserveL?.let { est.litres <= it } ?: (est.fraction?.let { it < 0.15 } == true)
        Row(verticalAlignment = Alignment.Bottom) {
            val value = stringResource(if (est.known) R.string.tile_about else R.string.tile_at_least, Fmt.quantity(est.litres, d.vehicle.fuelType))
            if (full) app.fuellog.ui.common.RollingText(value, MaterialTheme.typography.displaySmall) else Big(value)
            est.rangeKm?.let {
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.tile_range, Fmt.kmWhole(it)), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = if (full) 8.dp else 4.dp), maxLines = 1,
                )
            }
        }
        if (low) { Spacer(Modifier.height(4.dp)); StatusLabel(DueStatus.DUE_SOON, okText = null) }
        Spacer(Modifier.height(8.dp))
        est.fraction?.let { Gauge(it, if (low) StatusColors.warning else d.color) }
            ?: Sub(stringResource(R.string.tile_fuel_left_no_tank))
        if (full) {
            Spacer(Modifier.height(8.dp))
            val r = est.lastReading
            Sub(
                if (est.projectedKm >= 1 && est.kmPerDay != null)
                    stringResource(R.string.tile_fuel_left_basis_projected, Fmt.kmWhole(r.odometer), Fmt.shortDate(r.at), Fmt.kmWhole(est.kmPerDay))
                else stringResource(R.string.tile_fuel_left_basis, Fmt.kmWhole(r.odometer), Fmt.shortDate(r.at)),
                lines = 3,
            )
            if (!est.known) Sub(stringResource(R.string.tile_fuel_left_unknown), lines = 3)
        }
        Push()
        TextButton(onClick = a.onUpdateOdometer, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.height(40.dp)) {
            Text(stringResource(R.string.tile_update_odometer))
        }
    }
}

@Composable
private fun Gauge(fraction: Double, color: Color) {
    val desc = stringResource(R.string.tile_gauge_cd, (fraction * 100).toInt())
    Column(Modifier.semantics { contentDescription = desc }) {
        Box(
            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(color.copy(alpha = 0.18f)),
        ) {
            Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(color))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("E", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("½", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("F", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MileageTile(d: TileData, a: TileActions, modifier: Modifier) {
    val st = d.stats
    TileCard(stringResource(R.string.tile_mileage), a.onDashboard, modifier) {
        Big(st?.average?.let { Fmt.mileage(it, st.fuel) } ?: "—")
        Sub(
            when {
                st?.average == null -> stringResource(R.string.tile_mileage_wait)
                st.averageExact -> stringResource(R.string.tile_mileage_exact)
                else -> stringResource(R.string.tile_mileage_estimate)
            },
        )
        val points = st?.exactSegments?.sortedBy { it.endTime }?.map { it.kmpl }?.takeIf { it.size >= 2 }
            ?: st?.estimatePoints?.sortedBy { it.time }?.map { it.kmpl }
        if (points != null && points.size >= 2) {
            Push()
            MiniBars(points.takeLast(6), d.color, stringResource(R.string.tile_mileage_chart_cd, points.takeLast(6).joinToString { Fmt.mileage(it, st?.fuel ?: d.vehicle.fuelType) }))
        }
    }
}

@Composable
private fun SpendTile(d: TileData, a: TileActions, modifier: Modifier) {
    val zone = ZoneId.systemDefault()
    val now = YearMonth.now(zone)
    fun ym(ms: Long) = YearMonth.from(Instant.ofEpochMilli(ms).atZone(zone))
    val months = (5 downTo 0).map { now.minusMonths(it.toLong()) }
    val fuelBy = d.entries.groupBy { ym(it.dateTime) }.mapValues { (_, l) -> l.sumOf { it.amount } }
    val otherBy = d.expenses.filter { !it.category.isIncome }.groupBy { ym(it.date) }.mapValues { (_, l) -> l.sumOf { it.amount } }
    val totals = months.map { (fuelBy[it] ?: 0.0) + (otherBy[it] ?: 0.0) }
    val fuel = fuelBy[now] ?: 0.0
    val other = otherBy[now] ?: 0.0
    val monthName = java.time.format.DateTimeFormatter.ofPattern("LLLL", java.util.Locale.getDefault()).format(now)
    TileCard(stringResource(R.string.tile_month_spend, monthName), a.onDashboard, modifier) {
        Big(Fmt.moneyWhole(d.currency, fuel + other))
        Sub(stringResource(R.string.tile_spend_split, Fmt.moneyWhole(d.currency, fuel), Fmt.moneyWhole(d.currency, other)), lines = 1)
        if (totals.any { it > 0 }) {
            Push()
            MiniBars(totals, d.color, stringResource(R.string.tile_spend_chart_cd, months.zip(totals).joinToString { (m, v) -> Fmt.month(m) + " " + Fmt.moneyWhole(d.currency, v) }))
        }
    }
}

@Composable
private fun NextRefuelTile(d: TileData, a: TileActions, modifier: Modifier) {
    val nr = d.stats?.nextRefuel
    // A petrol + CNG car's plan is for its next CNG fill.
    val title = when {
        nr != null && !nr.untilLight && d.stats?.fuel == app.fuellog.data.FuelType.CNG -> R.string.dual_plan_cng
        nr?.untilLight != false -> R.string.tile_light_at
        else -> R.string.tile_refuel_by
    }
    TileCard(stringResource(title), a.onDashboard, modifier) {
        if (nr == null) {
            Big("—")
            Sub(stringResource(R.string.tile_next_refuel_wait), lines = 3)
            return@TileCard
        }
        Big(Fmt.kmWhole(nr.atOdometer))
        val togo = d.fuelLeft?.let { nr.atOdometer - it.estimatedOdometer }
        Sub(
            when {
                togo == null -> stringResource(R.string.tile_range, Fmt.kmWhole(nr.rangeKm))
                togo <= 0 -> stringResource(R.string.tile_next_refuel_now)
                else -> stringResource(R.string.tile_next_refuel_togo, Fmt.kmWhole(togo))
            },
        )
    }
}

@Composable
private fun CostTile(d: TileData, a: TileActions, modifier: Modifier) {
    val st = d.stats
    TileCard(app.fuellog.domain.Units.swap(stringResource(R.string.main_cost_per_km)), a.onDashboard, modifier) {
        Big(st?.fuelCostPerKm?.let { Fmt.perKm(d.currency, it) } ?: "—")
        Sub(st?.fuelCostPerKm?.let { app.fuellog.domain.Units.swap(stringResource(R.string.tile_cost_100, Fmt.moneyWhole(d.currency, app.fuellog.domain.Units.perDist(it) * 100))) } ?: stringResource(R.string.tile_mileage_wait))
    }
}

@Composable
private fun ServiceTile(d: TileData, a: TileActions, modifier: Modifier) {
    val r = d.reminders.firstOrNull()
    TileCard(stringResource(R.string.tile_service), a.onReminders, modifier) {
        if (r == null) {
            Text(stringResource(R.string.tile_set_up), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Sub(stringResource(R.string.tile_service_empty), lines = 3)
            return@TileCard
        }
        Text(r.reminder.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Sub(reminderDueText(LocalContext.current, r.state))
        Push()
        StatusLabel(r.state.status)
    }
}

@Composable
private fun DocumentsTile(d: TileData, a: TileActions, modifier: Modifier) {
    val doc = d.documents.minByOrNull { it.state.daysLeft }
    TileCard(stringResource(R.string.tile_documents), a.onReminders, modifier) {
        if (doc == null) {
            Text(stringResource(R.string.tile_set_up), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Sub(stringResource(R.string.tile_documents_empty), lines = 3)
            return@TileCard
        }
        val x = doc.document
        Text(
            if (x.type == app.fuellog.data.DocumentType.OTHER) x.customName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.main_due_document)
            else stringResource(x.type.labelRes),
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val n = doc.state.daysLeft
        Sub(
            when {
                n < 0 -> androidx.compose.ui.res.pluralStringResource(R.plurals.main_doc_expired_days_ago, (-n).toInt(), -n)
                n == 0L -> stringResource(R.string.main_doc_expires_today)
                else -> androidx.compose.ui.res.pluralStringResource(R.plurals.main_doc_expires_in_days, n.toInt(), n)
            },
        )
        Push()
        StatusLabel(doc.state.status, okText = stringResource(R.string.rem_status_valid))
    }
}

@Composable
private fun PartsTile(d: TileData, a: TileActions, modifier: Modifier) {
    val c = LocalContext.current
    // A warranty ending within a month matters more than wear; otherwise the most worn part.
    val warranty = d.parts.filter { it.state.warrantyDaysLeft?.let { w -> w in 0..30 } == true }.minByOrNull { it.state.warrantyDaysLeft!! }
    val p = warranty ?: d.parts.firstOrNull()
    TileCard(stringResource(R.string.tile_parts), a.onReminders, modifier) {
        if (p == null) {
            Text(stringResource(R.string.tile_set_up), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Sub(stringResource(R.string.tile_parts_empty), lines = 3)
            return@TileCard
        }
        Text(partName(c, p.part), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Sub(
            if (warranty != null) warrantyText(c, p.part, p.state)!!
            else partLifeText(c, p.state) ?: stringResource(R.string.part_fitted_ago, ageText(c, p.state.ageDays)),
        )
        Push()
        if (warranty != null) StatusLabel(DueStatus.DUE_SOON)
        else if (p.state.used != null) StatusLabel(p.state.status, okText = stringResource(R.string.part_status_good))
    }
}

@Composable
private fun PriceTile(d: TileData, a: TileActions, modifier: Modifier) {
    val fuel = stringResource(d.vehicle.fuelType.labelRes)
    // One fuel only: a petrol + CNG car's CNG prices are per kg and can't share a line with petrol's.
    val main = d.vehicle.fuelType
    val recent = d.entries.filter { it.fuelFor(d.vehicle) == main }.take(12).reversed() // oldest first
    TileCard(stringResource(R.string.tile_price, fuel), a.onHistory, modifier) {
        val last = recent.lastOrNull()
        if (last == null) { Big("—"); return@TileCard }
        Big(Fmt.price(d.currency, last.pricePerUnit, main))
        if (recent.size >= 2) {
            val first = recent.first()
            val diff = last.pricePerUnit - first.pricePerUnit
            Sub(
                if (abs(diff) < 0.005) stringResource(R.string.tile_price_same, Fmt.shortDate(first.dateTime))
                else stringResource(
                    if (diff > 0) R.string.tile_price_up else R.string.tile_price_down,
                    Fmt.price(d.currency, abs(diff), main), Fmt.shortDate(first.dateTime),
                ),
            )
            Push()
            Sparkline(recent.map { it.pricePerUnit }, d.color, stringResource(R.string.tile_price_chart_cd, recent.joinToString { Fmt.price(d.currency, it.pricePerUnit, main) }))
        } else Sub(Fmt.shortDate(last.dateTime))
    }
}

// ---------------- Mini charts (one series, no axes; values are in the content description) ----------------

@Composable
private fun MiniBars(values: List<Double>, color: Color, description: String) {
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = description }) {
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (values.size - 1)) / values.size
        val r = 3.dp.toPx().coerceAtMost(w / 2)
        values.forEachIndexed { i, v ->
            val h = (v / max).toFloat() * size.height
            if (h <= 0f) {
                drawRect(color.copy(alpha = 0.25f), Offset(i * (w + gap), size.height - 1.dp.toPx()), Size(w, 1.dp.toPx()))
                return@forEachIndexed
            }
            val c = if (i == values.lastIndex) color else color.copy(alpha = 0.35f)
            // Rounded top, square base on the baseline.
            drawRoundRect(c, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(r, r))
            if (h > r) drawRect(c, Offset(i * (w + gap), size.height - r), Size(w, r))
        }
    }
}

@Composable
private fun Sparkline(values: List<Double>, color: Color, description: String) {
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = description }) {
        val lo = values.min(); val hi = values.max()
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val pad = 5.dp.toPx()
        fun pt(i: Int) = Offset(
            pad + i * (size.width - 2 * pad) / (values.size - 1),
            pad + (1 - ((values[i] - lo) / span).toFloat()) * (size.height - 2 * pad),
        )
        val path = Path().apply { values.indices.forEach { if (it == 0) moveTo(pt(it).x, pt(it).y) else lineTo(pt(it).x, pt(it).y) } }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val end = pt(values.lastIndex)
        drawCircle(surface, 5.dp.toPx(), end)
        drawCircle(color, 3.5.dp.toPx(), end)
    }
}

// ---------------- Odometer update ----------------

@Composable
fun UpdateOdometerDialog(estimate: FuelLeftEstimate?, lastKnown: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    val v = Fmt.parseDist(text)
    val error = v != null && (v < lastKnown || v > lastKnown + 20_000)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tile_update_odometer)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.tile_update_body), style = MaterialTheme.typography.bodyMedium)
                NumberField(
                    text, { text = it }, stringResource(R.string.tile_update_field), Modifier.fillMaxWidth(), suffix = app.fuellog.domain.Units.distLabel,
                    isError = error,
                    supporting = if (error) stringResource(R.string.tile_update_error, Fmt.kmWhole(lastKnown))
                    else estimate?.takeIf { it.projectedKm >= 1 }?.let { stringResource(R.string.tile_update_guess, Fmt.kmWhole(it.estimatedOdometer)) }
                        ?: stringResource(R.string.tile_update_last, Fmt.kmWhole(lastKnown)),
                )
            }
        },
        confirmButton = { TextButton(enabled = v != null && !error, onClick = { onSave(v!!) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
