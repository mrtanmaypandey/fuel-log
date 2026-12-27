package app.fuellog.ui.imports

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.FuelLogApp
import app.fuellog.R
import app.fuellog.data.Expense
import app.fuellog.data.ExpenseCategory
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Fuelio
import app.fuellog.data.FuelioCost
import app.fuellog.data.FuelioFile
import app.fuellog.data.FuelioRefuel
import app.fuellog.data.ImportDone
import app.fuellog.data.NotFuelioException
import app.fuellog.data.Vehicle
import app.fuellog.domain.MileageEngine
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.ColorDot
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.Tag
import app.fuellog.ui.common.repo
import app.fuellog.ui.settings.keepSafetyCopy
import app.fuellog.ui.settings.readFile
import app.fuellog.ui.theme.vehicleColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ImportStep {
    data object Pick : ImportStep
    data class Busy(val saving: Boolean) : ImportStep
    data class Failed(val fileName: String, val why: Why) : ImportStep
    data object Check : ImportStep
    data class Done(val done: ImportDone, val average: Double?, val exact: Boolean, val fuel: FuelType) : ImportStep

    enum class Why { NOT_FUELIO, CANT_OPEN, CANT_SAVE }
}

/** The file being checked and the choices made about it. [into] is null for a new vehicle. */
data class ImportDraft(
    val file: FuelioFile,
    val vehicles: List<Vehicle>,
    val into: Vehicle?,
    val refuels: List<FuelioRefuel>,
    val costs: List<FuelioCost>,
    val withCosts: Boolean = true,
    val categories: Map<String, ExpenseCategory> = emptyMap(),
) {
    val costsToAdd get() = if (withCosts) costs else emptyList()
    /** Refuels of the fuel that the chosen vehicle doesn't take. */
    val otherFuel get() = file.secondTank + file.refuels.size - Fuelio.fitting(file, into).size
    val alreadyHere get() = Fuelio.fitting(file, into).size - refuels.size + if (withCosts) file.costs.size - costs.size else 0
    fun categoryOf(c: FuelioCost) = Fuelio.category(c.category) ?: categories[c.category] ?: ExpenseCategory.OTHER
}

class ImportViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as FuelLogApp).repo
    private val ctx: Context get() = getApplication()

    var step by mutableStateOf<ImportStep>(ImportStep.Pick)
        private set
    var draft by mutableStateOf<ImportDraft?>(null)
        private set

    fun open(uri: Uri) {
        step = ImportStep.Busy(saving = false)
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { displayName(uri) }
            step = try {
                val file = withContext(Dispatchers.Default) { Fuelio.read(readFile(ctx, uri).decodeToString()) }
                val vehicles = repo.allVehiclesNow().filter { !it.archived }.sortedBy { it.createdAt }
                // The same name again is most likely the same vehicle, so a second import doesn't make a second one.
                draft = withDestination(ImportDraft(file, vehicles, null, emptyList(), emptyList()), vehicles.firstOrNull { it.name.equals(file.vehicleName, ignoreCase = true) })
                ImportStep.Check
            } catch (e: NotFuelioException) {
                ImportStep.Failed(name, ImportStep.Why.NOT_FUELIO)
            } catch (e: Exception) {
                ImportStep.Failed(name, ImportStep.Why.CANT_OPEN)
            }
        }
    }

    fun setInto(v: Vehicle?) {
        val d = draft ?: return
        viewModelScope.launch { draft = withDestination(d, v) }
    }

    fun setWithCosts(on: Boolean) { draft = draft?.copy(withCosts = on) }
    fun setCategory(name: String, c: ExpenseCategory) { draft = draft?.let { it.copy(categories = it.categories + (name to c)) } }

    fun save() {
        val d = draft ?: return
        if (step != ImportStep.Check) return
        step = ImportStep.Busy(saving = true)
        viewModelScope.launch {
            step = try {
                keepSafetyCopy(ctx, repo)
                val done = repo.importFuelio(d.file, d.into?.id, d.refuels, d.costsToAdd, d::categoryOf)
                val stats = MileageEngine.stats(done.vehicle, repo.entriesOldestFirst(done.vehicle.id))
                ImportStep.Done(done, stats.average, stats.averageExact, stats.fuel)
            } catch (e: Exception) {
                ImportStep.Failed("", ImportStep.Why.CANT_SAVE)
            }
        }
    }

    fun undo() {
        val s = step as? ImportStep.Done ?: return
        step = ImportStep.Busy(saving = true)
        viewModelScope.launch {
            try {
                repo.undoImport(s.done)
                step = ImportStep.Check
            } catch (e: Exception) {
                step = s
            }
        }
    }

    fun restart() { step = ImportStep.Pick }

    private suspend fun withDestination(d: ImportDraft, v: Vehicle?): ImportDraft {
        val entries: List<FuelEntry> = v?.let { repo.entriesOldestFirst(it.id) }.orEmpty()
        val expenses: List<Expense> = v?.let { repo.expenses(it.id).first() }.orEmpty()
        return withContext(Dispatchers.Default) {
            d.copy(into = v, refuels = Fuelio.newRefuels(d.file, entries, v), costs = Fuelio.newCosts(d.file, expenses))
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "?"
}

@Composable
fun ImportScreen(onBack: () -> Unit, onOpenVehicle: () -> Unit) {
    val vm: ImportViewModel = viewModel()
    val currency by repo().prefs.currency.collectAsStateWithLifecycle()
    // Phones label CSV files in many ways, so every file can be picked and its contents decide.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val pick = { picker.launch(arrayOf("*/*")) }
    var confirmUndo by remember { mutableStateOf(false) }

    val step = vm.step
    val back: () -> Unit = {
        when (step) {
            ImportStep.Check, is ImportStep.Failed -> vm.restart()
            is ImportStep.Busy -> Unit
            is ImportStep.Done -> onOpenVehicle()
            ImportStep.Pick -> onBack()
        }
    }
    BackHandler(enabled = step != ImportStep.Pick, onBack = back)

    val importTitle = stringResource(R.string.import_from_fuelio)
    when (step) {
        ImportStep.Pick -> Page(importTitle, back, actions = { Primary(stringResource(R.string.import_choose), onClick = pick) }) { PickContent() }
        is ImportStep.Busy -> Page(importTitle, back) {
            Column(
                Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(stringResource(if (step.saving) R.string.import_saving else R.string.import_reading))
            }
        }
        is ImportStep.Failed -> Page(importTitle, back, actions = {
            TwoButtons({ Primary(stringResource(R.string.import_choose_other), onClick = pick) }, { Secondary(stringResource(R.string.action_cancel), onBack) })
        }) { FailedContent(step) }
        ImportStep.Check -> vm.draft?.let { d ->
            Page(stringResource(R.string.import_check_title), back, wide = true, actions = {
                val any = d.refuels.isNotEmpty() || d.costsToAdd.isNotEmpty()
                Primary(
                    if (any) stringResource(R.string.import_button, counts(d.refuels.size, d.costsToAdd.size)) else stringResource(R.string.import_nothing),
                    enabled = any, onClick = vm::save,
                )
            }) { CheckContent(d, currency, vm) }
        }
        is ImportStep.Done -> Page(null, back, actions = {
            TwoButtons(
                { Primary(stringResource(R.string.import_open_vehicle, step.done.vehicle.name), onClick = onOpenVehicle) },
                { Secondary(stringResource(R.string.import_undo)) { confirmUndo = true } },
            )
        }) { DoneContent(step) }
    }

    if (confirmUndo) AlertDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text(stringResource(R.string.import_undo_title)) },
        text = { Text(stringResource(R.string.import_undo_detail)) },
        confirmButton = { TextButton(onClick = { confirmUndo = false; vm.undo() }) { Text(stringResource(R.string.import_undo_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Scrolling content with the buttons always in reach below it. */
@Composable
private fun Page(
    title: String?, onBack: () -> Unit, wide: Boolean = false,
    actions: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = { if (title != null) BackTopBar(title, onBack) },
        bottomBar = {
            if (actions != null) Column(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                HorizontalDivider()
                Centered {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
                }
            }
        },
    ) { padding ->
        Centered(Modifier.padding(padding).fillMaxSize(), maxWidth = if (wide) 1100.dp else 720.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
        }
    }
}

@Composable
private fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text) }
}

@Composable
private fun Secondary(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text) }
}

/** Two buttons: stacked on a phone, side by side on a wide screen, where height is short. */
@Composable
private fun TwoButtons(primary: @Composable () -> Unit, secondary: @Composable () -> Unit) {
    if (LocalConfiguration.current.screenWidthDp >= 600) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.weight(1f)) { secondary() }
        Box(Modifier.weight(1f)) { primary() }
    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { primary(); secondary() }
}

@Composable
private fun InfoCard(container: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = container), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Heading(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })

@Composable
private fun counts(refuels: Int, costs: Int): String {
    val r = pluralStringResource(R.plurals.settings_count_refuels, refuels, refuels)
    val c = pluralStringResource(R.plurals.import_count_costs, costs, costs)
    return if (costs == 0) r else if (refuels == 0) c else stringResource(R.string.import_both, r, c)
}

@Composable
private fun PickContent() {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        listOf(
            R.string.import_step1 to R.string.import_step1_detail,
            R.string.import_step2 to R.string.import_step2_detail,
            R.string.import_step3 to R.string.import_step3_detail,
        ).forEachIndexed { i, (title, detail) ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                    Muted(stringResource(detail))
                }
            }
        }
        InfoCard {
            Text(stringResource(R.string.import_across), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.import_across_yes))
            Muted(stringResource(R.string.import_across_no))
        }
    }
}

@Composable
private fun FailedContent(step: ImportStep.Failed) {
    val (title, detail) = when (step.why) {
        ImportStep.Why.NOT_FUELIO -> R.string.import_wrong_title to stringResource(R.string.import_wrong_detail, step.fileName)
        ImportStep.Why.CANT_OPEN -> R.string.import_open_title to stringResource(R.string.import_open_detail, step.fileName)
        ImportStep.Why.CANT_SAVE -> R.string.import_failed_title to stringResource(R.string.import_failed_detail)
    }
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (step.why == ImportStep.Why.NOT_FUELIO) InfoCard {
            Text(stringResource(R.string.import_try), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.import_try_csv))
            Muted(stringResource(R.string.import_try_zip))
        }
    }
}

@Composable
private fun CheckContent(d: ImportDraft, currency: String, vm: ImportViewModel) {
    BoxWithConstraints(Modifier.padding(bottom = 16.dp)) {
        val left: @Composable ColumnScope.() -> Unit = { Found(d); Warnings(d); Latest(d.file, currency) }
        val right: @Composable ColumnScope.() -> Unit = { Destination(d, vm); if (d.file.costs.isNotEmpty()) Costs(d, vm) }
        if (maxWidth >= 700.dp) Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp), content = left)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp), content = right)
        } else Column(verticalArrangement = Arrangement.spacedBy(20.dp)) { left(); right() }
    }
}

@Composable
private fun Found(d: ImportDraft) {
    val f = d.file
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColorDot(vehicleColor(d.into?.colorIndex ?: d.vehicles.size))
            Text(f.vehicleName, style = MaterialTheme.typography.titleMedium)
        }
        Row {
            listOf(f.refuelsFound to R.string.import_refuels, f.costs.size to R.string.import_costs).forEach { (n, label) ->
                Column(Modifier.weight(1f)) {
                    Text("$n", style = MaterialTheme.typography.headlineSmall)
                    Muted(stringResource(label))
                }
            }
        }
        f.refuels.lastOrNull()?.let { last ->
            Muted(stringResource(R.string.import_period, Fmt.date(f.refuels.first().dateTime), Fmt.date(last.dateTime)))
            Muted(stringResource(R.string.import_last_odometer, Fmt.km(f.refuels.maxOf { it.odometer })))
        }
    }
}

@Composable
private fun Warnings(d: ImportDraft) {
    val f = d.file
    val lines = buildList {
        if (f.withoutPrice > 0) add(pluralStringResource(R.plurals.import_warn_price, f.withoutPrice, f.withoutPrice))
        if (f.unreadable > 0) add(pluralStringResource(R.plurals.import_warn_unreadable, f.unreadable, f.unreadable))
        if (f.markedMissed > 0) add(pluralStringResource(R.plurals.import_warn_missed, f.markedMissed, f.markedMissed))
        if (d.otherFuel > 0) add(pluralStringResource(R.plurals.import_warn_second, d.otherFuel, d.otherFuel))
        if (f.secondFuel != null && d.into?.isDual == false && d.into.fuelType == FuelType.PETROL) add(stringResource(R.string.dual_import_becomes, d.into.name))
        if (!f.fuelTypeKnown && d.into == null) add(stringResource(R.string.import_warn_fuel))
        if (d.alreadyHere > 0) add(pluralStringResource(R.plurals.import_warn_here, d.alreadyHere, d.alreadyHere))
    }
    if (lines.isEmpty()) return
    InfoCard(MaterialTheme.colorScheme.secondaryContainer) {
        Text(stringResource(R.string.import_know), style = MaterialTheme.typography.titleMedium)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun Latest(f: FuelioFile, currency: String) {
    if (f.refuels.isEmpty()) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Heading(stringResource(R.string.import_look_right))
        f.refuels.takeLast(2).reversed().forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider()
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(Fmt.date(r.dateTime) + if (f.secondFuel != null) "  ·  " + stringResource(r.fuel.labelRes) else "", style = MaterialTheme.typography.titleSmall)
                    Text(Fmt.km(r.odometer), style = MaterialTheme.typography.bodySmall, color = muted)
                    if (r.isTankFull) Tag(stringResource(if (r.fuel == FuelType.CNG) R.string.dual_tag_full else R.string.main_tag_tank_full))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.money(currency, r.amount), style = MaterialTheme.typography.titleMedium)
                    Text("${Fmt.quantity(r.litres, r.fuel)} @ ${Fmt.price(currency, r.pricePerUnit, r.fuel)}", style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Destination(d: ImportDraft, vm: ImportViewModel) {
    if (d.vehicles.isEmpty()) return // the first vehicle: nothing to choose
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(stringResource(R.string.import_where))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = d.into == null, onClick = { vm.setInto(null) },
                label = { Text(stringResource(R.string.import_new_vehicle)) }, modifier = Modifier.heightIn(min = 48.dp),
            )
            d.vehicles.forEach { v ->
                FilterChip(
                    selected = d.into?.id == v.id, onClick = { vm.setInto(v) },
                    label = { Text(stringResource(R.string.import_add_to, v.name)) }, modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Muted(d.into?.let { stringResource(R.string.import_old_hint, it.name) } ?: stringResource(R.string.import_new_hint, d.file.vehicleName))
    }
}

@Composable
private fun Costs(d: ImportDraft, vm: ImportViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = d.withCosts, role = Role.Checkbox, onValueChange = vm::setWithCosts),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.import_costs_too), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Checkbox(checked = d.withCosts, onCheckedChange = null)
        }
        val unknown = d.file.unknownCategories
        if (d.withCosts && unknown.isNotEmpty()) {
            unknown.forEach { (name, n) -> CategoryChoice(name, n, d.categories[name] ?: ExpenseCategory.OTHER) { vm.setCategory(name, it) } }
            Muted(stringResource(R.string.import_category_hint))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryChoice(name: String, count: Int, chosen: ExpenseCategory, onChoose: (ExpenseCategory) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Muted(pluralStringResource(R.plurals.import_category, count, count, name))
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = stringResource(chosen.labelRes), onValueChange = {}, readOnly = true, singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ExpenseCategory.entries.forEach { c ->
                DropdownMenuItem(text = { Text(stringResource(c.labelRes)) }, onClick = { onChoose(c); open = false }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
    }
}

@Composable
private fun DoneContent(step: ImportStep.Done) {
    val done = step.done
    Column(Modifier.padding(top = 40.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
        }
        Text(
            stringResource(if (done.before == null) R.string.import_done_new else R.string.import_done_old, done.vehicle.name),
            style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.import_done_detail, counts(done.refuelIds.size, done.expenseIds.size)),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        step.average?.let {
            InfoCard {
                Muted(stringResource(R.string.import_average))
                Text(Fmt.mileage(it, step.fuel), style = MaterialTheme.typography.displaySmall)
                Muted(stringResource(when {
                    !step.exact -> R.string.import_average_estimate
                    done.before == null -> R.string.import_average_exact
                    else -> R.string.import_average_all // may also rest on fuel-light refuels logged here before
                }))
            }
        }
        // The fuel light is about petrol or diesel; CNG is filled up every time anyway.
        if (step.fuel != FuelType.CNG) InfoCard(MaterialTheme.colorScheme.primaryContainer) {
            Text(stringResource(R.string.import_tip), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.import_tip_detail), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
