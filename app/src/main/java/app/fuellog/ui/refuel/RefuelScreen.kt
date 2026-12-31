package app.fuellog.ui.refuel

import androidx.compose.foundation.layout.widthIn
import app.fuellog.ui.theme.GlassCard
import androidx.compose.ui.res.stringResource
import app.fuellog.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.data.FuelType
import app.fuellog.domain.Field
import app.fuellog.domain.RefuelIssue
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.DateTimeRow
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.repo
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefuelScreen(vehicleId: String, entryId: String?, onDone: () -> Unit) {
    val repository = repo()
    val vm: RefuelViewModel = viewModel { RefuelViewModel(repository, vehicleId, entryId) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val f = vm.form
    val currency by repository.prefs.currency.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.done) { if (f.done) onDone() }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(
                title = f.vehicle?.let {
                    stringResource(if (entryId == null) R.string.entry_refuel_add_title_vehicle else R.string.entry_refuel_edit_title_vehicle, it.name)
                } ?: stringResource(if (entryId == null) R.string.entry_refuel_add_title else R.string.entry_refuel_edit_title),
                onBack = onDone,
                actions = {
                    if (f.original != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.entry_refuel_delete_cd)) }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = app.fuellog.ui.theme.LocalGlass.current.raised, shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), border = app.fuellog.ui.theme.glassEdge()) {
                Centered(Modifier.navigationBarsPadding().imePadding()) {
                    // Changing a saved refuel rewrites mileage history: hold to confirm. New ones save on a tap.
                    if (f.original != null) {
                        app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.entry_save_changes), { vm.save() }, Modifier.fillMaxWidth().padding(16.dp), enabled = f.loaded)
                    } else Button(
                        onClick = { if (vm.save()) haptics.confirm() else haptics.reject() },
                        enabled = f.loaded,
                        modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
                    ) { Text(stringResource(R.string.entry_refuel_save), style = MaterialTheme.typography.titleMedium) }
                }
            }
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (f.vehicle?.isDual == true) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(FuelType.CNG, FuelType.PETROL).forEachIndexed { i, t ->
                            SegmentedButton(
                                selected = f.fuel == t, onClick = { vm.setFuel(t) }, shape = SegmentedButtonDefaults.itemShape(i, 2),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(t.labelRes)) }
                        }
                    }
                }
                DateTimeRow(f.dateTime, vm::setDateTime)

                val cng = f.fuel == FuelType.CNG
                val odo = f.odometerValue
                val since = if (odo != null && f.lastOdometer != null && odo > f.lastOdometer) odo - f.lastOdometer else null
                NumberField(
                    f.odometer, vm::setOdometer, stringResource(R.string.entry_odometer), Modifier.fillMaxWidth(), suffix = app.fuellog.domain.Units.distLabel,
                    supporting = when {
                        f.showErrors && f.odometerError -> stringResource(R.string.entry_odometer_error)
                        since != null -> app.fuellog.domain.Units.swap(stringResource(R.string.entry_odometer_since_last, Fmt.kmPlain(since)))
                        f.lastOdometer != null -> stringResource(R.string.entry_odometer_last_reading, Fmt.km(f.lastOdometer))
                        else -> stringResource(R.string.entry_odometer_hint)
                    },
                    isError = f.showErrors && f.odometerError,
                )

                NumberField(
                    f.amount, { vm.setNumber(Field.AMOUNT, it) }, stringResource(R.string.entry_amount_paid), Modifier.fillMaxWidth(),
                    prefix = currency, isError = f.showErrors && f.amountError,
                    highlighted = f.computed == Field.AMOUNT,
                    supporting = if (f.computed == Field.AMOUNT) stringResource(R.string.entry_calculated) else null,
                )
                if (f.presets.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        f.presets.forEach { p ->
                            SuggestionChip(
                                onClick = { vm.setNumber(Field.AMOUNT, Fmt.input(p)) },
                                label = { Text(Fmt.money(currency, p)) },
                                modifier = Modifier.height(48.dp),
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    NumberField(
                        f.price, { vm.setNumber(Field.PRICE, it) }, if (cng) stringResource(R.string.dual_price_per_kg) else app.fuellog.domain.Units.swap(stringResource(R.string.entry_price_per_litre)), Modifier.weight(1f),
                        prefix = currency, isError = f.showErrors && f.priceError,
                        highlighted = f.computed == Field.PRICE,
                        supporting = if (f.computed == Field.PRICE) stringResource(R.string.entry_calculated) else null,
                    )
                    NumberField(
                        f.litres, { vm.setNumber(Field.LITRES, it) }, if (cng) stringResource(R.string.dual_kg) else app.fuellog.domain.Units.swap(stringResource(R.string.entry_litres)), Modifier.weight(1f),
                        suffix = if (cng) f.fuel.unit else app.fuellog.domain.Units.volLabel, isError = f.showErrors && f.litresError,
                        highlighted = f.computed == Field.LITRES,
                        supporting = if (f.computed == Field.LITRES) stringResource(R.string.entry_calculated) else null,
                    )
                }
                Text(
                    if (cng) stringResource(R.string.dual_two_of_three_hint) else app.fuellog.domain.Units.swap(stringResource(R.string.entry_two_of_three_hint)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (f.asksLight) CheckRow(
                    stringResource(R.string.entry_fuel_light),
                    stringResource(R.string.entry_fuel_light_detail),
                    f.fuelLight, vm::setFuelLight,
                )
                if (f.asksFull) CheckRow(
                    stringResource(if (cng) R.string.dual_full else R.string.entry_tank_full),
                    stringResource(if (cng) R.string.dual_full_detail else R.string.entry_tank_full_detail), f.tankFull, vm::setTankFull)

                // Only imported refuels can have this mark, so only they show it. Untick it once the missing one is added.
                if (f.original?.missedBefore == true) {
                    CheckRow(stringResource(R.string.entry_missed), stringResource(R.string.entry_missed_detail), f.missedBefore, vm::setMissedBefore)
                }

                f.issues.forEach { IssueCard(it, f.fuel, currency) }
                if (f.hasBlocking) {
                    CheckRow(
                        stringResource(R.string.entry_override),
                        stringResource(R.string.entry_override_detail),
                        f.override, vm::setOverride,
                        emphasise = f.showErrors && !f.override,
                    )
                }

                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.station, onValueChange = vm::setStation,
                    label = { Text(stringResource(R.string.entry_station_label)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.note, onValueChange = vm::setNote,
                    label = { Text(stringResource(R.string.entry_note_label)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                f.original?.let {
                    Text(
                        stringResource(R.string.entry_entered_by, it.enteredByName, Fmt.date(it.createdAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.entry_refuel_delete_title)) },
            text = { Text(stringResource(R.string.entry_refuel_delete_body)) },
confirmButton = { app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.action_delete), { confirmDelete = false; vm.delete() }, Modifier.widthIn(min = 176.dp), tone = app.fuellog.ui.common.HoldTone.Danger) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun CheckRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit, emphasise: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = 16.dp))
        Column {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (emphasise) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun IssueCard(issue: RefuelIssue, fuel: FuelType, currency: String) {
    val text = when (issue) {
        is RefuelIssue.BelowStart -> stringResource(R.string.entry_issue_below_start, Fmt.km(issue.startOdometer))
        is RefuelIssue.BelowPrevious -> stringResource(R.string.entry_issue_below_previous, Fmt.date(issue.dateTime), Fmt.km(issue.odometer))
        is RefuelIssue.AboveNext -> stringResource(R.string.entry_issue_above_next, Fmt.date(issue.dateTime), Fmt.km(issue.odometer))
        is RefuelIssue.OverTank ->
            if (fuel == FuelType.CNG) stringResource(R.string.dual_over_cylinder, Fmt.quantity(issue.litres, fuel), Fmt.input(issue.capacity, 1))
            else app.fuellog.domain.Units.swap(stringResource(R.string.entry_issue_over_tank, Fmt.quantity(issue.litres, fuel), Fmt.inputVol(issue.capacity, 1)))
        is RefuelIssue.PriceJump -> stringResource(R.string.entry_issue_price_jump, issue.percent, Fmt.price(currency, issue.reference, fuel))
        is RefuelIssue.LongGap -> stringResource(R.string.entry_issue_long_gap, Fmt.km(issue.distance), Fmt.km(issue.usual))
    }
    val colors = if (issue.blocking) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
    }
    GlassCard(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = stringResource(if (issue.blocking) R.string.entry_issue_error_cd else R.string.entry_issue_warning_cd), modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
