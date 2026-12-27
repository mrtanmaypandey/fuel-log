package app.fuellog.ui.history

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

    Scaffold(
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
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    listOf(R.string.entry_tab_refuels, R.string.entry_tab_expenses).forEachIndexed { i, labelRes ->
                        SegmentedButton(selected = tab == i, onClick = { tab = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(labelRes)) }
                    }
                }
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
                                    EntryRow(e, v, currency, distances[e.id], onClick = { onEdit(e.id) },
                                        modifier = Modifier.background(MaterialTheme.colorScheme.surface))
                                }
                            }
                        }
                    }
                } else {
                    val list = expenses ?: return@Column
                    if (list.isEmpty()) Empty(stringResource(R.string.entry_expenses_empty))
                    else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                            grouped(list, { it.date }, { it.id }, { month -> Fmt.money(currency, month.sumOf { it.amount }) }) { e ->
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
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(e.category.labelRes), style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(Fmt.shortDate(e.date), e.odometer?.let { Fmt.km(it) }).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            e.note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        Spacer(Modifier.size(12.dp))
        Text(Fmt.money(currency, e.amount), style = MaterialTheme.typography.titleMedium)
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
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}
