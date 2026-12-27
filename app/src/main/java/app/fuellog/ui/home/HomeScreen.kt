package app.fuellog.ui.home

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.R
import app.fuellog.data.DocumentType
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleDocument
import app.fuellog.domain.DueStatus
import app.fuellog.domain.MileageEngine
import app.fuellog.domain.ReminderState
import app.fuellog.ui.reminders.StatusLabel
import app.fuellog.ui.reminders.reminderDueText
import app.fuellog.ui.reminders.remindersFor
import androidx.compose.material3.OutlinedButton
import app.fuellog.domain.VehicleStats
import app.fuellog.ui.dashboard.ExactTag
import app.fuellog.ui.dashboard.nextRefuelDetail
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.ColorDot
import app.fuellog.ui.common.EntryRow
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.distancesSincePrevious
import app.fuellog.ui.common.fuelLabel
import app.fuellog.ui.common.repo
import app.fuellog.ui.theme.vehicleColor
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val loaded: Boolean = false,
    val vehicles: List<Vehicle> = emptyList(),
    val selected: Vehicle? = null,
    val entries: List<FuelEntry> = emptyList(), // newest first
    val currency: String = "₹",
    val stats: VehicleStats? = null,
    /** Service items and documents that need attention, most urgent first. */
    val due: List<DueItem> = emptyList(),
)

/** Either a service reminder ([reminderTitle] + [reminderState]) or a document ([document] + [docDaysLeft]). Text is resolved in Compose. */
data class DueItem(
    val status: DueStatus,
    val reminderTitle: String? = null,
    val reminderState: ReminderState? = null,
    val document: VehicleDocument? = null,
    val docDaysLeft: Long = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val repo: Repository) : ViewModel() {
    private val selectedId = MutableStateFlow(repo.prefs.selectedVehicleId)

    val state: StateFlow<HomeState> =
        combine(repo.vehicles().map { all -> all.filter { !it.archived } }, selectedId, repo.prefs.currency) { v, id, c -> Triple(v, id, c) }
            .flatMapLatest { (vehicles, id, currency) ->
                val selected = vehicles.firstOrNull { it.id == id } ?: vehicles.firstOrNull()
                if (selected == null) flowOf(HomeState(loaded = true, vehicles = vehicles, currency = currency))
                else combine(repo.entries(selected.id), remindersFor(repo, selected.id)) { entries, rs ->
                    val due = rs.reminders.filter { it.state.status != DueStatus.OK }
                        .map { DueItem(it.state.status, reminderTitle = it.reminder.title, reminderState = it.state) } +
                        rs.documents.filter { it.state.status != DueStatus.OK }.map {
                            DueItem(it.state.status, document = it.document, docDaysLeft = it.state.daysLeft)
                        }
                    HomeState(
                        true, vehicles, selected, entries, currency,
                        MileageEngine.stats(selected, entries),
                        due.sortedBy { if (it.status == DueStatus.OVERDUE) 0 else 1 },
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun select(id: String) {
        selectedId.value = id
        repo.prefs.selectedVehicleId = id
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddVehicle: () -> Unit,
    onEditVehicle: (String) -> Unit,
    onRefuel: (String) -> Unit,
    onEditEntry: (vehicleId: String, entryId: String) -> Unit,
    onHistory: (String) -> Unit,
    onSettings: () -> Unit,
    onImport: () -> Unit,
    onDashboard: (String) -> Unit,
    onCompare: () -> Unit,
    onAddExpense: (String) -> Unit,
    onReminders: (String) -> Unit,
) {
    val repository = repo()
    val vm: HomeViewModel = viewModel { HomeViewModel(repository) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                actions = {
                    if (state.vehicles.size >= 2) TextButton(onClick = onCompare, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.main_compare)) }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.main_settings)) }
                },
            )
        },
    ) { padding ->
        Centered(Modifier.padding(padding), maxWidth = 1100.dp) {
            when {
                !state.loaded -> Unit
                state.selected == null -> EmptyState(onAddVehicle, onImport)
                else -> VehicleHome(state, vm::select, onAddVehicle, onEditVehicle, onRefuel, onEditEntry, onHistory, onDashboard, onAddExpense, onReminders)
            }
        }
    }
}

@Composable
private fun EmptyState(onAddVehicle: () -> Unit, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.main_empty_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.main_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddVehicle, modifier = Modifier.height(56.dp)) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.main_add_vehicle))
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.import_home_link), textAlign = TextAlign.Center) }
        Spacer(Modifier.height(24.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.main_tip_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.main_tip_body),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun VehicleHome(
    state: HomeState,
    onSelect: (String) -> Unit,
    onAddVehicle: () -> Unit,
    onEditVehicle: (String) -> Unit,
    onRefuel: (String) -> Unit,
    onEditEntry: (String, String) -> Unit,
    onHistory: (String) -> Unit,
    onDashboard: (String) -> Unit,
    onAddExpense: (String) -> Unit,
    onReminders: (String) -> Unit,
) {
    val vehicle = state.selected!!
    val entries = state.entries
    val distances = distancesSincePrevious(entries)

    val chips: @Composable () -> Unit = {
        val addVehicleDesc = stringResource(R.string.main_add_vehicle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.vehicles, key = { it.id }) { v ->
                FilterChip(
                    selected = v.id == vehicle.id,
                    onClick = { onSelect(v.id) },
                    label = { Text(v.name) },
                    leadingIcon = { ColorDot(vehicleColor(v.colorIndex)) },
                    modifier = Modifier.height(48.dp),
                )
            }
            item {
                AssistChip(
                    onClick = onAddVehicle,
                    label = { Text(stringResource(R.string.action_add)) },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp)) },
                    modifier = Modifier.height(48.dp).semantics { contentDescription = addVehicleDesc },
                )
            }
        }
    }
    val actions: @Composable () -> Unit = {
        Column {
            Button(
                onClick = { onRefuel(vehicle.id) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(64.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.main_add_refuel), style = MaterialTheme.typography.titleMedium)
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { onAddExpense(vehicle.id) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.main_add_expense)) }
                OutlinedButton(onClick = { onReminders(vehicle.id) }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text(if (state.due.isEmpty()) stringResource(R.string.main_reminders) else stringResource(R.string.main_reminders_count, state.due.size))
                }
            }
        }
    }
    val recent = entries.take(5)
    fun LazyListScope.recentItems() {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.main_recent_refuels), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                if (entries.isNotEmpty()) TextButton(onClick = { onHistory(vehicle.id) }, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.main_see_all)) }
            }
        }
        if (entries.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.main_no_refuels),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        recent.forEachIndexed { i, e ->
            item(key = e.id) {
                EntryRow(e, vehicle, state.currency, distances[e.id], onClick = { onEditEntry(vehicle.id, e.id) })
                if (i < recent.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Car head units and phones in landscape: wide and short. Two panes keep "Add refuel" on screen.
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item { chips() }
                    if (state.due.isNotEmpty()) item { DueCard(state.due) { onReminders(vehicle.id) } }
                    item { SummaryCard(vehicle, entries, state.stats, state.currency, onEditVehicle, onDashboard) }
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
                    item { actions() }
                    recentItems()
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item { chips() }
                if (state.due.isNotEmpty()) item { DueCard(state.due) { onReminders(vehicle.id) } }
                item { SummaryCard(vehicle, entries, state.stats, state.currency, onEditVehicle, onDashboard) }
                item { actions() }
                recentItems()
            }
        }
    }
}

@Composable
private fun SummaryCard(
    vehicle: Vehicle,
    entries: List<FuelEntry>,
    stats: VehicleStats?,
    currency: String,
    onEdit: (String) -> Unit,
    onDashboard: (String) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val thisMonth = YearMonth.now(zone)
    val monthSpend = entries
        .filter { YearMonth.from(Instant.ofEpochMilli(it.dateTime).atZone(zone)) == thisMonth }
        .sumOf { it.amount }
    val last = entries.firstOrNull()
    val lastOdo = last?.odometer ?: vehicle.startOdometer
    val summaryLine = stringResource(R.string.main_summary_line, stringResource(vehicle.type.labelRes), fuelLabel(vehicle.fuelType, vehicle.secondFuel), Fmt.km(lastOdo))

    Card(
        onClick = { onDashboard(vehicle.id) },
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(vehicleColor(vehicle.colorIndex), size = 14)
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(vehicle.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onEdit(vehicle.id) }) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.main_edit_vehicle)) }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(if (stats?.dual != null) R.string.dual_avg_mileage else R.string.main_avg_mileage), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stats?.average?.let { Fmt.mileage(it, stats.fuel) } ?: "—",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.size(10.dp))
                if (stats?.average != null) ExactTag(stats.averageExact)
            }
            if (stats?.average == null) {
                Text(
                    if (stats?.dual != null) stringResource(R.string.dual_shows_after)
                    else pluralStringResource(R.plurals.main_shows_after, MileageEngine.MIN_ENTRIES, MileageEngine.MIN_ENTRIES),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(stringResource(R.string.main_cost_per_km), stats?.fuelCostPerKm?.let { Fmt.perKm(currency, it) } ?: "—", Modifier.weight(1f))
                Stat(stringResource(R.string.main_fuel_this_month), Fmt.money(currency, monthSpend), Modifier.weight(1f))
            }
            val nr = stats?.nextRefuel
            if (nr != null) {
                Spacer(Modifier.height(12.dp))
                Stat(
                    stringResource(if (nr.untilLight) R.string.main_light_expected else if (stats.fuel == FuelType.CNG) R.string.dual_plan_cng else R.string.main_plan_refuel),
                    Fmt.kmWhole(nr.atOdometer),
                )
                Text(
                    nextRefuelDetail(nr, stats.fuel, currency),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { onDashboard(vehicle.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.main_stats_charts))
            }
        }
    }
}

@Composable
private fun DueCard(items: List<DueItem>, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.take(3).forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val title: String
                        val detail: String
                        val rs = d.reminderState
                        val doc = d.document
                        if (rs != null) {
                            title = d.reminderTitle.orEmpty()
                            detail = reminderDueText(LocalContext.current, rs)
                        } else {
                            title = if (doc == null) "" else if (doc.type == DocumentType.OTHER) {
                                doc.customName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.main_due_document)
                            } else stringResource(doc.type.labelRes)
                            val n = d.docDaysLeft
                            detail = if (n < 0) pluralStringResource(R.plurals.main_doc_expired_days_ago, (-n).toInt(), -n)
                            else if (n == 0L) stringResource(R.string.main_doc_expires_today)
                            else pluralStringResource(R.plurals.main_doc_expires_in_days, n.toInt(), n)
                        }
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusLabel(d.status)
                }
            }
            if (items.size > 3) Text(stringResource(R.string.main_and_more, items.size - 3), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
