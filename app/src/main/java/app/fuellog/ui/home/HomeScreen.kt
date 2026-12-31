package app.fuellog.ui.home

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.fuellog.ui.common.rememberHaptics
import androidx.compose.ui.graphics.Color
import app.fuellog.ui.common.GlidePills
import app.fuellog.ui.theme.GlassButton
import app.fuellog.ui.theme.GlassCard
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import app.fuellog.ui.common.AppIcons
import app.fuellog.ui.reminders.ReminderItem
import app.fuellog.ui.reminders.PartItem
import app.fuellog.ui.reminders.DocumentItem
import app.fuellog.domain.FuelLeftEstimate
import app.fuellog.domain.FuelLeft
import app.fuellog.data.Expense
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
    val expenses: List<Expense> = emptyList(),
    val fuelLeft: FuelLeftEstimate? = null,
    val reminders: List<ReminderItem> = emptyList(),
    val documents: List<DocumentItem> = emptyList(),
    val parts: List<PartItem> = emptyList(),
    val odometer: Double = 0.0,
    val layout: List<TileSlot> = HomeLayout.parse(null),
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
                else combine(
                    repo.entries(selected.id), remindersFor(repo, selected.id), repo.expenses(selected.id), repo.readings(), repo.prefs.homeTiles,
                ) { entries, rs, expenses, readings, tiles ->
                    val due = rs.reminders.filter { it.state.status != DueStatus.OK }
                        .map { DueItem(it.state.status, reminderTitle = it.reminder.title, reminderState = it.state) } +
                        rs.documents.filter { it.state.status != DueStatus.OK }.map {
                            DueItem(it.state.status, document = it.document, docDaysLeft = it.state.daysLeft)
                        }
                    val stats = MileageEngine.stats(selected, entries)
                    HomeState(
                        true, vehicles, selected, entries, currency, stats,
                        due.sortedBy { if (it.status == DueStatus.OVERDUE) 0 else 1 },
                        expenses = expenses,
                        // Not for petrol + CNG: the app can't tell which fuel the car is burning, so neither tank can be tracked.
                        fuelLeft = if (selected.isDual) null else FuelLeft.estimate(
                            selected, entries, expenses, readings.filter { it.vehicleId == selected.id }, stats.average, System.currentTimeMillis(),
                        ),
                        reminders = rs.reminders, documents = rs.documents, parts = rs.parts, odometer = rs.odometer,
                        layout = HomeLayout.parse(tiles),
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun select(id: String) {
        selectedId.value = id
        repo.prefs.selectedVehicleId = id
    }

    fun saveReading(vehicleId: String, odometer: Double) {
        viewModelScope.launch { repo.saveReading(vehicleId, odometer) }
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
    onCustomise: () -> Unit,
) {
    val repository = repo()
    val vm: HomeViewModel = viewModel { HomeViewModel(repository) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                colors = app.fuellog.ui.common.clearTopBar(),
                actions = {
                    if (state.selected != null) IconButton(onClick = onCustomise) { Icon(AppIcons.Tune, contentDescription = stringResource(R.string.tile_customise)) }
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
                else -> VehicleHome(state, vm::select, onAddVehicle, onEditVehicle, onRefuel, onEditEntry, onHistory, onDashboard, onAddExpense, onReminders, onCustomise, vm::saveReading)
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
        GlassCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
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
    onCustomise: () -> Unit,
    onSaveReading: (String, Double) -> Unit,
) {
    val vehicle = state.selected!!
    val accent = vehicleColor(vehicle.colorIndex)
    androidx.compose.runtime.LaunchedEffect(accent) { app.fuellog.ui.theme.AmbientLight.accent = accent }
    var updating by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val tileData = TileData(
        vehicle, state.entries, state.expenses, state.stats, state.fuelLeft, state.reminders, state.documents, state.parts,
        state.currency, vehicleColor(vehicle.colorIndex),
    )
    val tileActions = TileActions(
        onDashboard = { onDashboard(vehicle.id) }, onReminders = { onReminders(vehicle.id) },
        onHistory = { onHistory(vehicle.id) }, onUpdateOdometer = { updating = true },
    )
    val tiles: @Composable () -> Unit = {
        Column {
            TileGrid(state.layout, tileData, tileActions)
            TextButton(onClick = onCustomise, modifier = Modifier.padding(start = 8.dp).height(48.dp)) {
                Icon(AppIcons.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tile_customise))
            }
        }
    }
    if (updating) {
        UpdateOdometerDialog(state.fuelLeft, state.odometer, onDismiss = { updating = false }) { odo ->
            updating = false
            haptics.confirm()
            onSaveReading(vehicle.id, odo)
        }
    }
    val entries = state.entries
    val distances = distancesSincePrevious(entries)

    val vehicleColors = state.vehicles.associate { it.id to vehicleColor(it.colorIndex) }
    val chips: @Composable () -> Unit = {
        val addVehicleDesc = stringResource(R.string.main_add_vehicle)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            GlidePills(
                options = state.vehicles, selected = vehicle, label = { it.name }, onSelect = { onSelect(it.id) },
                colorOf = { vehicleColors[it.id] },
                leading = { ColorDot(vehicleColors[it.id] ?: Color.Gray) },
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.size(8.dp))
            app.fuellog.ui.theme.GlassButton(
                onClick = onAddVehicle,
                modifier = Modifier.size(56.dp).semantics { contentDescription = addVehicleDesc },
                contentPadding = PaddingValues(0.dp),
            ) { Icon(Icons.Default.Add, contentDescription = null) }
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
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GlassButton(onClick = { onAddExpense(vehicle.id) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.main_add_expense)) }
                GlassButton(onClick = { onReminders(vehicle.id) }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text(if (state.due.isEmpty()) stringResource(R.string.main_reminders) else stringResource(R.string.main_reminders_count, state.due.size))
                }
            }
        }
    }
    val recent = entries.take(5)
    fun LazyListScope.recentItems() {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp),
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
        if (recent.isNotEmpty()) item(key = "recent") {
            // One glass panel for the list, so it reads as a group under its heading.
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                recent.forEachIndexed { i, e ->
                    EntryRow(e, vehicle, state.currency, distances[e.id], onClick = { onEditEntry(vehicle.id, e.id) })
                    if (i < recent.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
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
                    item { VehicleHeader(vehicle, state.odometer, onEditVehicle, onDashboard) }
                    item { tiles() }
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
                item { VehicleHeader(vehicle, state.odometer, onEditVehicle, onDashboard) }
                item { actions() }
                item { Spacer(Modifier.height(4.dp)); tiles() }
                recentItems()
            }
        }
    }
}

@Composable
private fun VehicleHeader(vehicle: Vehicle, odometer: Double, onEdit: (String) -> Unit, onDashboard: (String) -> Unit) {
    val summaryLine = stringResource(R.string.main_summary_line, stringResource(vehicle.type.labelRes), fuelLabel(vehicle.fuelType, vehicle.secondFuel), Fmt.km(odometer))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ColorDot(vehicleColor(vehicle.colorIndex), size = 14)
        Spacer(Modifier.size(8.dp))
        Column(Modifier.weight(1f)) {
            Text(vehicle.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(summaryLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { onDashboard(vehicle.id) }, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.tile_charts)) }
        IconButton(onClick = { onEdit(vehicle.id) }) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.main_edit_vehicle)) }
    }
}

@Composable
private fun DueCard(items: List<DueItem>, onClick: () -> Unit) {
    GlassCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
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
