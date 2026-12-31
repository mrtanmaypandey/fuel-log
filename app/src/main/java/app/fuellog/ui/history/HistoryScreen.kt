package app.fuellog.ui.history

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import app.fuellog.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.EntryRow
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.distancesSincePrevious
import app.fuellog.ui.common.repo
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(private val repo: Repository, vehicleId: String) : ViewModel() {
    val vehicle: StateFlow<Vehicle?> =
        repo.vehicles().map { all -> all.firstOrNull { it.id == vehicleId } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val entries: StateFlow<List<FuelEntry>?> =
        repo.entries(vehicleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val expenses: StateFlow<List<Expense>?> =
        repo.expenses(vehicleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setDeleted(e: FuelEntry, deleted: Boolean) { viewModelScope.launch { repo.setEntryDeleted(e, deleted) } }
    fun setDeleted(e: Expense, deleted: Boolean) { viewModelScope.launch { repo.setExpenseDeleted(e, deleted) } }
}

@Composable
fun HistoryScreen(
    vehicleId: String,
    initialTab: Int,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onAdd: () -> Unit,
    onEditExpense: (String) -> Unit,
    onAddExpense: () -> Unit,
) {
    val repository = repo()
    val vm: HistoryViewModel = viewModel { HistoryViewModel(repository, vehicleId) }
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val currency by repository.prefs.currency.collectAsStateWithLifecycle()
    val refuelDeletedMsg = stringResource(R.string.entry_refuel_deleted)
    val expenseDeletedMsg = stringResource(R.string.entry_expense_deleted)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }

    val undoLabel = stringResource(R.string.action_undo)
    fun undoable(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(message, actionLabel = undoLabel, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = { BackTopBar(stringResource(R.string.entry_history_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = if (tab == 0) onAdd else onAddExpense,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(if (tab == 0) R.string.entry_add_refuel else R.string.entry_add_expense)) },
            )
        },
    ) { padding ->
        Centered(Modifier.padding(padding)) {
            Column {
                val tabNames = listOf(stringResource(R.string.entry_tab_refuels), stringResource(R.string.entry_tab_expenses))
                app.fuellog.ui.common.GlidePills(listOf(0, 1), tab, { tabNames[it] }, { tab = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), fillWidth = true)
                if (tab == 0) {
                    val list = entries ?: return@Column
                    val v = vehicle ?: return@Column
                    if (list.isEmpty()) Empty(stringResource(R.string.entry_refuels_empty))
                    else {
                        val distances = distancesSincePrevious(list)
                        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                            grouped(list, { it.dateTime }, { it.id }, { month ->
                                "${Fmt.money(currency, month.sumOf { it.amount })} · ${Fmt.quantity(month, v)}"
                            }) { e ->
                                SwipeToDelete(onDelete = {
                                    vm.setDeleted(e, true)
                                    undoable(refuelDeletedMsg) { vm.setDeleted(e, false) }
                                }) {
                                    EntryRow(e, v, currency, distances[e.id], onClick = { onEdit(e.id) })
                                }
                            }
                        }
                    }
                } else {
                    val list = expenses ?: return@Column
                    if (list.isEmpty()) Empty(stringResource(R.string.entry_expenses_empty))
                    else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                            grouped(list, { it.date }, { it.id }, { month -> Fmt.money(currency, month.filter { !it.category.isIncome }.sumOf { it.amount }) }) { e ->
                                SwipeToDelete(onDelete = {
                                    vm.setDeleted(e, true)
                                    undoable(expenseDeletedMsg) { vm.setDeleted(e, false) }
                                }) {
                                    ExpenseRow(e, currency, onClick = { onEditExpense(e.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Items grouped under month headers that show that month's total. Items are newest first. */
private fun <T> LazyListScope.grouped(
    items: List<T>,
    time: (T) -> Long,
    key: (T) -> String,
    total: (List<T>) -> String,
    row: @Composable (T) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    items.groupBy { YearMonth.from(Instant.ofEpochMilli(time(it)).atZone(zone)) }.forEach { (month, list) ->
        item(key = "h-$month") { MonthHeader(Fmt.month(month), total(list)) }
        items(list, key = key) { e ->
            row(e)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun MonthHeader(title: String, total: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .background(app.fuellog.ui.theme.LocalGlass.current.raised, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text(total, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ExpenseRow(e: Expense, currency: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(e.category.labelRes), style = MaterialTheme.typography.titleSmall)
                e.tag?.let { Spacer(Modifier.size(8.dp)); app.fuellog.ui.common.Tag(it) }
                if (e.photo != null) {
                    Spacer(Modifier.size(8.dp))
                    Icon(app.fuellog.ui.common.AppIcons.Photo, contentDescription = stringResource(R.string.exp_has_photo), modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                listOfNotNull(Fmt.shortDate(e.date), e.odometer?.let { Fmt.km(it) }, e.paymentMethod?.let { stringResource(it.labelRes) }).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            e.note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        Spacer(Modifier.size(16.dp))
        if (e.category.isIncome) Text("+" + Fmt.money(currency, e.amount), style = MaterialTheme.typography.titleMedium, color = app.fuellog.ui.reminders.StatusColors.good)
        else Text(Fmt.money(currency, e.amount), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) { onDelete(); true } else false
        },
    )
    val haptics = app.fuellog.ui.common.rememberHaptics()
    // One detent when the swipe passes the point where letting go deletes, and again if pulled back.
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(state.targetValue) {
        val now = state.targetValue == SwipeToDismissBoxValue.EndToStart
        if (now != armed) { armed = now; haptics.detent() }
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            // Rows are see-through glass, so the red only appears while a row is being swiped.
            if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}
