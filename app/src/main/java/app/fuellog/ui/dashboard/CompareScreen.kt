package app.fuellog.ui.dashboard

import app.fuellog.ui.theme.GlassCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import app.fuellog.R
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.data.FuelType
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.domain.MileageEngine
import app.fuellog.domain.TimeRange
import app.fuellog.domain.VehicleStats
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.repo
import app.fuellog.ui.theme.vehicleColor
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class CompareRow(val vehicle: Vehicle, val stats: VehicleStats, val months: Double)

data class CompareState(
    val loaded: Boolean = false,
    val range: TimeRange = TimeRange.ALL,
    val rows: List<CompareRow> = emptyList(),
    val currency: String = "₹",
)

class CompareViewModel(repo: Repository) : ViewModel() {
    private val range = MutableStateFlow(TimeRange.ALL)

    val state: StateFlow<CompareState> = combine(
        repo.vehicles(), repo.allEntries(), range, repo.prefs.currency,
    ) { vehicles, entries, r, currency ->
        val now = System.currentTimeMillis()
        val from = r.from(now)
        val byVehicle = entries.groupBy { it.vehicleId }
        val rows = vehicles.filter { !it.archived }.map { v ->
            val list = byVehicle[v.id].orEmpty()
            val start = from ?: list.minOfOrNull { it.dateTime } ?: now
            // Months covered, at least one so a new vehicle isn't divided by zero.
            val months = (ChronoUnit.DAYS.between(java.time.Instant.ofEpochMilli(start), java.time.Instant.ofEpochMilli(now)) / 30.44)
                .coerceAtLeast(1.0)
            CompareRow(v, MileageEngine.stats(v, list, from), months)
        }
        CompareState(true, r, rows, currency)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompareState())

    fun setRange(r: TimeRange) { range.value = r }
}

@Composable
fun CompareScreen(onBack: () -> Unit) {
    val repository = repo()
    val vm: CompareViewModel = viewModel { CompareViewModel(repository) }
    val s by vm.state.collectAsStateWithLifecycle()
    val c = s.currency

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, topBar = { BackTopBar(stringResource(R.string.dash_compare_title), onBack) }) { padding ->
        if (!s.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                item { RangeChips(s.range, vm::setRange) }
                item {
                    Metric(stringResource(R.string.dash_metric_mileage), stringResource(if (s.rows.map { it.stats.fuel == FuelType.CNG }.distinct().size > 1) R.string.dual_compare_units else R.string.dash_higher_better),
                        s.rows, { it.stats.average }, { r, x -> Fmt.mileage(x, r.stats.fuel) },
                        estimated = { r -> r.stats.average != null && !r.stats.averageExact })
                }
                item { Metric(app.fuellog.domain.Units.swap(stringResource(R.string.dash_stat_fuel_cost_km)), stringResource(R.string.dash_lower_better), s.rows, { it.stats.fuelCostPerKm }, { _, x -> Fmt.perKm(c, x) }) }
                item {
                    Metric(stringResource(R.string.dash_fuel_spend_month), stringResource(R.string.dash_avg_over_period), s.rows,
                        { r -> r.stats.totalSpent.takeIf { r.stats.entryCount > 0 }?.div(r.months) }, { _, x -> Fmt.moneyWhole(c, x) })
                }
                item {
                    Metric(stringResource(R.string.dash_distance_title), stringResource(R.string.dash_avg_over_period), s.rows,
                        { r -> r.stats.distance.takeIf { it > 0 }?.div(r.months) }, { _, x -> Fmt.kmWhole(x) })
                }
                item { Metric(stringResource(R.string.dash_total_fuel_spend), null, s.rows, { r -> r.stats.totalSpent.takeIf { r.stats.entryCount > 0 } }, { _, x -> Fmt.moneyWhole(c, x) }) }
            }
        }
    }
}

/** One metric as horizontal bars, one row per vehicle, named on the left and valued at the tip. */
@Composable
private fun Metric(
    title: String,
    subtitle: String?,
    rows: List<CompareRow>,
    value: (CompareRow) -> Double?,
    format: (CompareRow, Double) -> String,
    estimated: (CompareRow) -> Boolean = { false },
) {
    val values = rows.map(value)
    val max = values.filterNotNull().maxOrNull() ?: 0.0
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            rows.forEachIndexed { i, r ->
                val v = values[i]
                val label = v?.let { if (estimated(r)) stringResource(R.string.dash_val_est, format(r, it)) else format(r, it) } ?: stringResource(R.string.dash_no_data)
                val rowDesc = stringResource(R.string.dash_compare_row_desc, r.vehicle.name, label)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = rowDesc },
                ) {
                    Text(r.vehicle.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(96.dp), maxLines = 1)
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val labelSpace = 120.dp
                        val track = (maxWidth - labelSpace).coerceAtLeast(0.dp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (v != null && max > 0) {
                                Bar(vehicleColor(r.vehicle.colorIndex), track * (v / max).toFloat())
                                Spacer(Modifier.size(8.dp))
                            }
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (v == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bar(color: Color, width: androidx.compose.ui.unit.Dp) {
    // Square at the baseline (left), 4dp rounded at the data end.
    Box(
        Modifier
            .width(width.coerceAtLeast(2.dp))
            .height(20.dp)
            .background(color, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
    )
}
