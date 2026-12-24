package app.fuellog.ui.expense

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import app.fuellog.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.data.Expense
import app.fuellog.data.ExpenseCategory
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.DateTimeRow
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.repo
import kotlinx.coroutines.launch

data class ExpenseForm(
    val loaded: Boolean = false,
    val vehicle: Vehicle? = null,
    val original: Expense? = null,
    val date: Long = System.currentTimeMillis(),
    val category: ExpenseCategory = ExpenseCategory.SERVICE,
    val amount: String = "",
    val odometer: String = "",
    val note: String = "",
    val showErrors: Boolean = false,
    val done: Boolean = false,
) {
    val amountError get() = Fmt.parse(amount)?.let { it <= 0 } ?: true
    val odometerError get() = odometer.isNotBlank() && Fmt.parse(odometer) == null
}

class ExpenseEditViewModel(
    private val repo: Repository,
    private val vehicleId: String,
    private val id: String?,
    presetCategory: ExpenseCategory?,
    presetNote: String?,
    presetOdometer: Double?,
) : ViewModel() {
    var form by mutableStateOf(ExpenseForm())
        private set

    init {
        viewModelScope.launch {
            val v = repo.vehicle(vehicleId) ?: run { form = form.copy(done = true); return@launch }
            val e = id?.let { repo.expense(it) }
            form = if (e == null) {
                ExpenseForm(
                    loaded = true, vehicle = v,
                    category = presetCategory ?: ExpenseCategory.SERVICE,
                    note = presetNote ?: "",
                    odometer = presetOdometer?.let { Fmt.input(it, 1) } ?: "",
                )
            } else {
                ExpenseForm(
                    loaded = true, vehicle = v, original = e, date = e.date, category = e.category,
                    amount = Fmt.input(e.amount), odometer = e.odometer?.let { Fmt.input(it, 1) } ?: "", note = e.note ?: "",
                )
            }
        }
    }

    fun update(f: ExpenseForm) { form = f }

    fun save() {
        val f = form
        val v = f.vehicle ?: return
        if (f.amountError || f.odometerError) { form = f.copy(showErrors = true); return }
        val base = f.original ?: Expense(
            id = "", vehicleId = v.id, date = 0, category = f.category, amount = 0.0, odometer = null, note = null,
            enteredByDeviceId = "", enteredByName = "", createdAt = 0, updatedAt = 0,
        )
        viewModelScope.launch {
            repo.saveExpense(
                base.copy(
                    date = f.date, category = f.category, amount = Fmt.parse(f.amount)!!,
                    odometer = Fmt.parse(f.odometer), note = f.note.trim().ifEmpty { null },
                )
            )
            form = form.copy(done = true)
        }
    }

    fun delete() {
        val e = form.original ?: return
        viewModelScope.launch { repo.setExpenseDeleted(e, true); form = form.copy(done = true) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditScreen(
    vehicleId: String,
    expenseId: String?,
    presetCategory: ExpenseCategory? = null,
    presetNote: String? = null,
    presetOdometer: Double? = null,
    onDone: () -> Unit,
) {
    val repository = repo()
    val vm: ExpenseEditViewModel = viewModel { ExpenseEditViewModel(repository, vehicleId, expenseId, presetCategory, presetNote, presetOdometer) }
    val f = vm.form
    val currency by repository.prefs.currency.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.done) { if (f.done) onDone() }

    Scaffold(
        topBar = {
            BackTopBar(
                f.vehicle?.let {
                    stringResource(if (expenseId == null) R.string.entry_expense_add_title_vehicle else R.string.entry_expense_edit_title_vehicle, it.name)
                } ?: stringResource(if (expenseId == null) R.string.entry_expense_add_title else R.string.entry_expense_edit_title),
                onDone,
            ) {
                if (f.original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.entry_expense_delete_cd)) }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Centered(Modifier.navigationBarsPadding().imePadding()) {
                    Button(onClick = vm::save, enabled = f.loaded, modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp)) {
                        Text(stringResource(R.string.entry_expense_save), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DateTimeRow(f.date) { vm.update(f.copy(date = it)) }
                Text(stringResource(R.string.entry_category), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpenseCategory.entries.forEach { c ->
                        FilterChip(
                            selected = f.category == c,
                            onClick = { vm.update(f.copy(category = c)) },
                            label = { Text(stringResource(c.labelRes)) },
                            modifier = Modifier.height(48.dp),
                        )
                    }
                }
                NumberField(
                    f.amount, { vm.update(f.copy(amount = it)) }, stringResource(R.string.entry_amount), Modifier.fillMaxWidth(), prefix = currency,
                    isError = f.showErrors && f.amountError, supporting = if (f.showErrors && f.amountError) stringResource(R.string.entry_amount_error) else null,
                )
                NumberField(
                    f.odometer, { vm.update(f.copy(odometer = it)) }, stringResource(R.string.entry_odometer_optional), Modifier.fillMaxWidth(), suffix = "km",
                    isError = f.showErrors && f.odometerError,
                    supporting = stringResource(R.string.entry_odometer_optional_hint),
                )
                OutlinedTextField(
                    value = f.note, onValueChange = { vm.update(f.copy(note = it)) },
                    label = { Text(stringResource(R.string.entry_note_label)) },
                    placeholder = { Text(stringResource(R.string.entry_expense_note_placeholder)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.entry_expense_delete_title)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
