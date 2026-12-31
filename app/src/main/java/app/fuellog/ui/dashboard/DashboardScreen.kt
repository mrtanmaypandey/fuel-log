package app.fuellog.ui.dashboard

import app.fuellog.ui.theme.GlassCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.fuellog.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.domain.MileageEngine
import app.fuellog.domain.MonthTotals
import app.fuellog.domain.NextRefuel
import app.fuellog.domain.TimeRange
import app.fuellog.domain.VehicleStats
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.ChartCard
import app.fuellog.ui.common.ColumnChart
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.Legend
import app.fuellog.ui.common.LegendItem
import app.fuellog.ui.common.Tag
import app.fuellog.ui.common.TimeChart
import app.fuellog.ui.common.TimePoint
import app.fuellog.ui.common.repo
import app.fuellog.ui.theme.vehicleColor
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DashboardState(
    val vehicle: Vehicle? = null,
    val vehicleCount: Int = 0,
    val range: TimeRange = TimeRange.ALL,
    val entries: List<FuelEntry> = emptyList(),
    val stats: VehicleStats? = null,
    val months: List<MonthTotals> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    /** Non-fuel spend per month, aligned with [months]. */
    val otherByMonth: List<Double> = emptyList(),
    val currency: String = "₹",
    /** Money received in the period (reimbursements and so on); not part of [expenses]. */
    val received: Double = 0.0,
) {
    val otherTotal: Double get() = expenses.sumOf { it.amount }
    /** Fuel burned plus every other expense, per km driven in the period. */
    val runningCostPerKm: Double?
        get() {
            val st = stats ?: return null
            val fuel = st.fuelCostPerKm ?: return null
            return if (st.distance > 0) fuel + (otherTotal - received) / st.distance else null
        }
}

class DashboardViewModel(repo: Repository, vehicleId: String) : ViewModel() {
    private val range = MutableStateFlow(TimeRange.ALL)

    val state: StateFlow<DashboardState> = combine(
        repo.vehicles(), repo.entries(vehicleId), repo.expenses(vehicleId), range, repo.prefs.currency,
    ) { vehicles, entries, allExpenses, r, currency ->
        val v = vehicles.firstOrNull { it.id == vehicleId }
        val from = r.from()
        val inRange = entries.filter { from == null || it.dateTime >= from }
        val zone = ZoneId.systemDefault()
        val fromMonth = from?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) }
        val inPeriod = allExpenses.filter { from == null || it.date >= from }
        val expenses = inPeriod.filter { !it.category.isIncome }
        val otherMap = expenses.groupBy { YearMonth.from(Instant.ofEpochMilli(it.date).atZone(zone)) }
            .mapValues { (_, l) -> l.sumOf { it.amount } }
        // Month axis covers both refuels and expenses.
        val fuelMonths = MileageEngine.monthly(entries).filter { fromMonth == null || it.month >= fromMonth }.associateBy { it.month }
        val allMonths = (fuelMonths.keys + otherMap.keys)
        val months = if (allMonths.isEmpty()) emptyList() else generateSequence(allMonths.min()) { it.plusMonths(1) }
            .takeWhile { it <= allMonths.max() }
            .map { fuelMonths[it] ?: MonthTotals(it, 0.0, 0.0, 0.0) }.toList()
        DashboardState(
            vehicle = v,
            vehicleCount = vehicles.count { !it.archived },
            range = r,
            entries = inRange,
            stats = v?.let { MileageEngine.stats(it, entries, from) },
            months = months,
            expenses = expenses,
            otherByMonth = months.map { otherMap[it.month] ?: 0.0 },
            received = inPeriod.filter { it.category.isIncome }.sumOf { it.amount },
            currency = currency,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    fun setRange(r: TimeRange) { range.value = r }
}

@Composable
fun DashboardScreen(vehicleId: String, onBack: () -> Unit, onCompare: () -> Unit) {
    val repository = repo()
    val vm: DashboardViewModel = viewModel { DashboardViewModel(repository, vehicleId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val v = s.vehicle

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(v?.name ?: "", onBack) {
                if (s.vehicleCount >= 2) TextButton(onClick = onCompare) { Text(stringResource(R.string.dash_compare)) }
            }
        },
    ) { padding ->
        val stats = s.stats ?: return@Scaffold
        if (v == null) return@Scaffold
        Centered(Modifier.padding(padding), maxWidth = 1200.dp) {
            val color = vehicleColor(v.colorIndex)
            val nr = stats.nextRefuel
            val top = buildList<@Composable () -> Unit> {
                add { HeroCard(stats) }
                if (nr != null) add { NextRefuelCard(nr, stats.fuel, s.currency) }
            }
            val charts = buildList<@Composable () -> Unit> {
                add { MileageChart(stats, color) }
                add { SpendChart(s.months, s.otherByMonth, s.currency, color) }
                if (s.expenses.isNotEmpty()) add { ExpenseCategories(s.expenses, s.currency, color) }
                add { DistanceChart(s.months, color) }
                s.entries.groupBy { it.fuelFor(v) }.toSortedMap(compareByDescending { it }).ifEmpty { mapOf(stats.fuel to emptyList()) }
                    .forEach { (fuel, list) -> add { PriceChart(list, fuel, v.isDual, s.currency, color) } }
            }
            BoxWithConstraints {
                // Wide screens (head units, tablets, landscape): two cards per row.
                val columns = if (maxWidth >= 720.dp) 2 else 1
                LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    item { RangeChips(s.range, vm::setRange) }
                    (top.chunked(columns)).forEach { row -> item { CardRow(row, columns) } }
                    item { StatGrid(s, stats, s.currency) }
                    (charts.chunked(columns)).forEach { row -> item { CardRow(row, columns) } }
                }
            }
        }
    }
}

@Composable
private fun CardRow(cards: List<@Composable () -> Unit>, columns: Int) {
    if (columns == 1) { cards.forEach { it() }; return }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        cards.forEach { Box(Modifier.weight(1f)) { it() } }
        repeat(columns - cards.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
fun RangeChips(selected: TimeRange, onSelect: (TimeRange) -> Unit) {
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val names = TimeRange.entries.associateWith { stringResource(it.labelRes) }
    app.fuellog.ui.common.GlidePills(TimeRange.entries, selected, { names.getValue(it) }, onSelect, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), fillWidth = true)
}

@Composable
private fun HeroCard(stats: VehicleStats) {
    GlassCard(
        Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(if (stats.dual != null) R.string.dual_avg_mileage else R.string.dash_avg_mileage), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                app.fuellog.ui.common.RollingText(
                    stats.average?.let { Fmt.mileage(it, stats.fuel) } ?: "—",
                    MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.size(16.dp))
                if (stats.average != null) ExactTag(stats.averageExact)
            }
            Text(
                when {
                    stats.dual != null -> stringResource(if (stats.average == null) R.string.dual_shows_after else if (stats.dual.petrolCounted) R.string.dual_avg_note else R.string.dual_avg_note_high)
                    stats.average == null -> stringResource(R.string.dash_avg_none, MileageEngine.MIN_ENTRIES)
                    stats.averageExact -> pluralStringResource(R.plurals.dash_avg_exact, stats.exactCount, stats.exactCount)
                    else -> stringResource(R.string.dash_avg_est, stats.entryCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ExactTag(exact: Boolean) {
    if (exact) Tag(stringResource(R.string.dash_exact), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    else Tag(stringResource(R.string.dash_estimated), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NextRefuelCard(nr: NextRefuel, fuel: FuelType, currency: String) {
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(if (nr.untilLight) R.string.dash_fuel_light_expected else if (fuel == FuelType.CNG) R.string.dual_plan_cng else R.string.dash_plan_refuel),
                style = MaterialTheme.typography.labelLarge,
            )
            app.fuellog.ui.common.RollingText(Fmt.kmWhole(nr.atOdometer), MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(nextRefuelDetail(nr, fuel, currency), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun nextRefuelDetail(nr: NextRefuel, fuel: FuelType, currency: String): String =
    if (nr.after.isTankFull) stringResource(if (fuel == FuelType.CNG) R.string.dual_next_full else R.string.dash_next_full, Fmt.kmWhole(nr.rangeKm))
    else stringResource(R.string.dash_next_last, Fmt.money(currency, nr.after.amount), Fmt.quantity(nr.after.litres, fuel), Fmt.kmWhole(nr.rangeKm))

@Composable
private fun StatGrid(s: DashboardState, stats: VehicleStats, currency: String) {
    val d = stats.dual
    val tiles = listOfNotNull(
        app.fuellog.domain.Units.swap(stringResource(R.string.dash_stat_run_cost_km)) to (s.runningCostPerKm?.let { Fmt.perKm(currency, it) } ?: "—"),
        stringResource(R.string.dash_stat_other_expenses) to Fmt.moneyWhole(currency, s.otherTotal),
        if (s.received > 0) stringResource(R.string.dash_stat_received) to Fmt.moneyWhole(currency, s.received) else null,
        stringResource(R.string.dash_stat_latest_mileage) to (stats.latest?.let { if (stats.latestExact) Fmt.mileage(it, stats.fuel) else stringResource(R.string.dash_latest_est, Fmt.mileage(it, stats.fuel)) } ?: "—"),
        app.fuellog.domain.Units.swap(stringResource(R.string.dash_stat_fuel_cost_km)) to (stats.fuelCostPerKm?.let { Fmt.perKm(currency, it) } ?: "—"),
        stringResource(R.string.dash_stat_spent_fuel) to Fmt.moneyWhole(currency, stats.totalSpent),
        stringResource(R.string.dash_stat_fuel_bought) to Fmt.quantity(s.entries, s.vehicle!!),
        d?.let { stringResource(R.string.dual_cng_cost_km) to (it.cngCostPerKm?.let { c -> Fmt.perKm(currency, c) } ?: "—") },
        d?.let { stringResource(R.string.dual_petrol_cost_km) to (it.petrolCostPerKm?.let { c -> Fmt.perKm(currency, c) } ?: "—") },
        d?.let { stringResource(R.string.dual_cng_spent) to Fmt.moneyWhole(currency, it.cngSpent) },
        d?.let { stringResource(R.string.dual_petrol_spent) to Fmt.moneyWhole(currency, it.petrolSpent) },
        d?.petrolMileage?.let { stringResource(R.string.dual_petrol_mileage) to Fmt.mileage(it, FuelType.PETROL) },
        stringResource(R.string.dash_stat_distance) to Fmt.kmWhole(stats.distance),
        stringResource(R.string.dash_stat_refuels) to stats.entryCount.toString(),
        stringResource(R.string.dash_stat_avg_between) to (stats.avgKmBetween?.let { Fmt.kmWhole(it) } ?: "—"),
        stringResource(R.string.dash_stat_avg_refuel) to (stats.avgAmount?.let { Fmt.moneyWhole(currency, it) } ?: "—"),
        stringResource(R.string.dash_stat_best_mileage) to (stats.best?.let { Fmt.mileage(it, stats.fuel) } ?: "—"),
        stringResource(R.string.dash_stat_worst_mileage) to (stats.worst?.let { Fmt.mileage(it, stats.fuel) } ?: "—"),
        stringResource(R.string.dash_stat_since_refuel) to (stats.lastEntryTime?.let { daysAgo(it) } ?: "—"),
    )
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        app.fuellog.ui.common.RollingText(value, MaterialTheme.typography.titleMedium)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    }
}

@Composable
private fun daysAgo(ms: Long): String {
    val days = ((System.currentTimeMillis() - ms) / 86_400_000L).coerceAtLeast(0).toInt()
    return if (days == 0) stringResource(R.string.dash_today) else pluralStringResource(R.plurals.dash_days, days, days)
}

@Composable
private fun EmptyChart(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
}

@Composable
private fun MileageChart(stats: VehicleStats, color: androidx.compose.ui.graphics.Color) {
    val line = stats.estimatePoints.map { TimePoint(it.time, app.fuellog.domain.Units.effFor(it.kmpl, stats.fuel)) }
    val dots = stats.exactSegments.map { TimePoint(it.endTime, app.fuellog.domain.Units.effFor(it.kmpl, stats.fuel)) }
    val dotColor = MaterialTheme.colorScheme.onSurface
    LocalConfiguration.current
    val res = LocalContext.current.resources
    val table = (stats.exactSegments.map { it.endTime to stringResource(R.string.dash_val_exact, Fmt.mileage(it.kmpl, stats.fuel)) } +
        stats.estimatePoints.map { it.time to stringResource(R.string.dash_val_est, Fmt.mileage(it.kmpl, stats.fuel)) })
        .sortedByDescending { it.first }.map { Fmt.date(it.first) to it.second }

    ChartCard(
        title = stringResource(R.string.dash_mileage_title),
        subtitle = if (stats.fuel == FuelType.CNG) app.fuellog.domain.Units.swap(stringResource(R.string.dual_km_per_kg)) else app.fuellog.domain.Units.swap(stringResource(R.string.dash_km_per_litre)),
        table = table,
        legend = if (line.isNotEmpty() && dots.isNotEmpty()) ({
            Legend(
                { LegendItem(color, stringResource(R.string.dash_legend_estimated, MileageEngine.DEFAULT_WINDOW), dot = false) },
                { LegendItem(dotColor, stringResource(R.string.dash_exact), dot = true) },
            )
        }) else null,
    ) {
        if (line.size + dots.size < 2) EmptyChart(stringResource(R.string.dash_needs_more))
        else TimeChart(
            line = line, dots = dots, lineColor = color, dotColor = dotColor,
            reference = stats.average?.let { app.fuellog.domain.Units.effFor(it, stats.fuel) }, referenceLabel = stats.average?.let { stringResource(R.string.dash_ref_avg, Fmt.mileage(it, stats.fuel)) },
            tip = { p, exact -> res.getString(if (exact) R.string.dash_tip_exact else R.string.dash_tip_est, Fmt.axisDate(p.time), Fmt.mileageShown(p.value, stats.fuel)) },
            description = stats.average?.let { stringResource(R.string.dash_mileage_desc_avg, Fmt.mileage(it, stats.fuel)) } ?: stringResource(R.string.dash_mileage_desc_none),
        )
    }
}

@Composable
private fun SpendChart(months: List<MonthTotals>, other: List<Double>, currency: String, color: androidx.compose.ui.graphics.Color) {
    val n = minOf(12, months.size)
    val shown = months.takeLast(n)
    val shownOther = other.takeLast(n)
    val hasOther = shownOther.any { it > 0 }
    val otherColor = MaterialTheme.colorScheme.onSurfaceVariant
    LocalConfiguration.current
    val res = LocalContext.current.resources
    ChartCard(
        title = stringResource(R.string.dash_spend_title),
        subtitle = if (months.size > 12) stringResource(R.string.dash_last_12) else null,
        table = months.indices.reversed().map { i ->
            Fmt.month(months[i].month) to
                if (other[i] > 0) stringResource(R.string.dash_spend_row_both, Fmt.money(currency, months[i].spent), Fmt.money(currency, other[i]))
                else stringResource(R.string.dash_spend_row_fuel, Fmt.money(currency, months[i].spent))
        },
        legend = if (hasOther) ({
            Legend({ LegendItem(color, stringResource(R.string.dash_legend_fuel), dot = true) }, { LegendItem(otherColor, stringResource(R.string.dash_legend_other), dot = true) })
        }) else null,
    ) {
        if (shown.isEmpty()) EmptyChart(stringResource(R.string.dash_nothing_spent))
        else ColumnChart(
            labels = shown.map { Fmt.monthAxis(it.month) },
            values = shown.map { it.spent },
            color = color,
            stacked = if (hasOther) shownOther else null,
            stackedColor = otherColor,
            valueLabel = { Fmt.moneyWhole(currency, it) },
            tip = { i ->
                if (shownOther[i] > 0) res.getString(R.string.dash_tip_spend_both, Fmt.month(shown[i].month), Fmt.moneyWhole(currency, shown[i].spent), Fmt.moneyWhole(currency, shownOther[i]))
                else res.getString(R.string.dash_tip_spend_fuel, Fmt.month(shown[i].month), Fmt.moneyWhole(currency, shown[i].spent))
            },
            description = stringResource(R.string.dash_spend_desc, Fmt.money(currency, shown.last().spent + shownOther.last())),
        )
    }
}

@Composable
private fun ExpenseCategories(expenses: List<Expense>, currency: String, color: androidx.compose.ui.graphics.Color) {
    val byCat = expenses.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } }.toList().sortedByDescending { it.second }
    val max = byCat.maxOf { it.second }
    ChartCard(
        title = stringResource(R.string.dash_cat_title),
        subtitle = stringResource(R.string.dash_cat_total, Fmt.moneyWhole(currency, byCat.sumOf { it.second })),
        table = byCat.map { stringResource(it.first.labelRes) to Fmt.money(currency, it.second) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            byCat.forEach { (cat, amount) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(cat.labelRes), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp), maxLines = 1)
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                        val track = (maxWidth - 90.dp).coerceAtLeast(0.dp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    .width((track * (amount / max).toFloat()).coerceAtLeast(2.dp))
                                    .height(16.dp)
                                    .background(color, androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(Fmt.moneyWhole(currency, amount), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DistanceChart(months: List<MonthTotals>, color: androidx.compose.ui.graphics.Color) {
    val shown = months.takeLast(12)
    ChartCard(
        title = stringResource(R.string.dash_distance_title),
        subtitle = stringResource(if (months.size > 12) R.string.dash_distance_sub_12 else R.string.dash_distance_sub),
        table = months.reversed().map { Fmt.month(it.month) to Fmt.km(it.km) },
    ) {
        if (shown.isEmpty() || shown.all { it.km == 0.0 }) EmptyChart(stringResource(R.string.dash_needs_two))
        else ColumnChart(
            labels = shown.map { Fmt.monthAxis(it.month) },
            values = shown.map { app.fuellog.domain.Units.dist(it.km) },
            color = color,
            valueLabel = { Fmt.distShown(it) },
            tip = { i -> "${Fmt.month(shown[i].month)} · ${Fmt.km(shown[i].km)}" },
            description = stringResource(R.string.dash_distance_desc, Fmt.km(shown.last().km)),
        )
    }
}

@Composable
private fun PriceChart(entries: List<FuelEntry>, fuel: FuelType, named: Boolean, currency: String, color: androidx.compose.ui.graphics.Color) {
    val pts = entries.sortedBy { it.dateTime }.map { TimePoint(it.dateTime, app.fuellog.domain.Units.priceFor(it.pricePerUnit, fuel)) }
    ChartCard(
        title = stringResource(R.string.dash_price_title) + if (named) " · " + stringResource(fuel.labelRes) else "",
        subtitle = if (fuel == FuelType.CNG) stringResource(R.string.dual_per_kg) else app.fuellog.domain.Units.swap(stringResource(R.string.dash_per_litre)),
        table = entries.sortedByDescending { it.dateTime }.map { Fmt.date(it.dateTime) to Fmt.price(currency, it.pricePerUnit, fuel) },
    ) {
        if (pts.size < 2) EmptyChart(stringResource(R.string.dash_needs_two))
        else TimeChart(
            line = pts, dots = emptyList(), lineColor = color, dotColor = color,
            reference = null, referenceLabel = null,
            tip = { p, _ -> "${Fmt.axisDate(p.time)} · ${Fmt.priceShown(currency, p.value, fuel)}" },
            description = stringResource(R.string.dash_price_desc, Fmt.priceShown(currency, pts.last().value, fuel)),
        )
    }
}
