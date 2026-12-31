package app.fuellog.ui.vehicle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.R
import app.fuellog.data.FuelType
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleType
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.fuelLabel
import app.fuellog.ui.common.repo
import app.fuellog.ui.theme.VEHICLE_COLOR_COUNT
import app.fuellog.ui.theme.vehicleColor
import kotlinx.coroutines.launch

data class VehicleForm(
    val loaded: Boolean = false,
    val original: Vehicle? = null,
    val name: String = "",
    val type: VehicleType = VehicleType.CAR,
    val fuelType: FuelType = FuelType.PETROL,
    val secondFuel: FuelType? = null,
    /** Refuels of both fuels are logged, so going back to one fuel would add up litres and kilograms. */
    val hasBothFuels: Boolean = false,
    val cng: String = "",
    val tank: String = "",
    val reserve: String = "",
    val startOdo: String = "",
    val colorIndex: Int = 0,
    val purchaseDate: Long? = null,
    val showErrors: Boolean = false,
    val done: Boolean = false,
) {
    val nameError get() = name.isBlank()
    val startOdoError get() = Fmt.parseDist(startOdo)?.let { it < 0 } ?: true
    val tankError get() = tank.isNotBlank() && (Fmt.parseVol(tank, fuelType)?.let { it <= 0 } ?: true)
    val reserveError get() = reserve.isNotBlank() && (Fmt.parseVol(reserve, fuelType)?.let { r -> r < 0 || Fmt.parseVol(tank, fuelType)?.let { r >= it } == true } ?: true)
    val cngError get() = secondFuel != null && cng.isNotBlank() && (Fmt.parse(cng)?.let { it <= 0 } ?: true)
    val valid get() = !nameError && !startOdoError && !tankError && !reserveError && !cngError
}

class VehicleEditViewModel(private val repo: Repository, private val id: String?) : ViewModel() {
    var form by mutableStateOf(VehicleForm())
        private set

    init {
        viewModelScope.launch {
            val v = id?.let { repo.vehicle(it) }
            form = if (v == null) {
                VehicleForm(loaded = true)
            } else {
                VehicleForm(
                    loaded = true, original = v, name = v.name, type = v.type, fuelType = v.fuelType, secondFuel = v.secondFuel,
                    hasBothFuels = v.isDual && repo.entriesOldestFirst(v.id).distinctBy { it.fuelFor(v) }.size > 1,
                    cng = v.cngCapacityKg?.let { Fmt.input(it) } ?: "",
                    tank = v.tankCapacityL?.let { Fmt.inputVol(it, fuel = v.fuelType) } ?: "",
                    reserve = v.reserveL?.let { Fmt.inputVol(it, fuel = v.fuelType) } ?: "",
                    startOdo = Fmt.inputDist(v.startOdometer, 1), colorIndex = v.colorIndex, purchaseDate = v.purchaseDate,
                )
            }
        }
    }

    fun update(f: VehicleForm) { form = f }

    fun save(): Boolean {
        val f = form
        if (!f.valid) { form = f.copy(showErrors = true); return false }
        viewModelScope.launch {
            val base = f.original ?: Vehicle(
                id = "", name = "", type = f.type, fuelType = f.fuelType, tankCapacityL = null, reserveL = null,
                startOdometer = 0.0, colorIndex = 0, createdAt = 0, updatedAt = 0, deviceId = "",
            )
            // Its refuels so far were CNG; from now on an unmarked one means petrol.
            if (base.fuelType == FuelType.CNG && f.secondFuel != null && base.id.isNotEmpty()) repo.markFuel(base.id, FuelType.CNG)
            val saved = repo.saveVehicle(
                base.copy(
                    name = f.name.trim(), type = f.type, fuelType = f.fuelType,
                    tankCapacityL = Fmt.parseVol(f.tank, f.fuelType), reserveL = Fmt.parseVol(f.reserve, f.fuelType),
                    startOdometer = Fmt.parseDist(f.startOdo)!!, colorIndex = f.colorIndex, purchaseDate = f.purchaseDate,
                    secondFuel = f.secondFuel, cngCapacityKg = if (f.secondFuel != null) Fmt.parse(f.cng) else null,
                )
            )
            if (f.original == null) repo.prefs.selectedVehicleId = saved.id
            form = form.copy(done = true)
        }
        return true
    }

    fun toggleArchive() {
        val v = form.original ?: return
        viewModelScope.launch {
            repo.setArchived(v, !v.archived)
            if (!v.archived && repo.prefs.selectedVehicleId == v.id) repo.prefs.selectedVehicleId = null
            form = form.copy(done = true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VehicleEditScreen(vehicleId: String?, onDone: () -> Unit) {
    val repository = repo()
    val vm: VehicleEditViewModel = viewModel { VehicleEditViewModel(repository, vehicleId) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val f = vm.form
    LaunchedEffect(f.done) { if (f.done) onDone() }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, topBar = { BackTopBar(stringResource(if (vehicleId == null) R.string.main_vehicle_add_title else R.string.main_edit_vehicle), onDone) }) { padding ->
        if (!f.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.name,
                    onValueChange = { vm.update(f.copy(name = it)) },
                    label = { Text(stringResource(R.string.main_vehicle_name)) },
                    placeholder = { Text(stringResource(R.string.main_vehicle_name_hint)) },
                    isError = f.showErrors && f.nameError,
                    supportingText = if (f.showErrors && f.nameError) ({ Text(stringResource(R.string.main_vehicle_name_error)) }) else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )

                val res = androidx.compose.ui.platform.LocalContext.current.resources
                Label(stringResource(R.string.main_vehicle_type))
                app.fuellog.ui.common.GlidePills(VehicleType.entries, f.type, { t -> res.getString(t.labelRes) }, { vm.update(f.copy(type = it)) }, Modifier.fillMaxWidth(), fillWidth = true, haptic = false)

                Label(stringResource(R.string.main_vehicle_fuel))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (FuelType.entries.map { it to null } + (FuelType.PETROL to FuelType.CNG)).forEach { (fuel, second) ->
                        val selected = f.fuelType == fuel && f.secondFuel == second
                        FilterChip(
                            selected = selected, enabled = selected || !f.hasBothFuels,
                            onClick = { vm.update(f.copy(fuelType = fuel, secondFuel = second)) },
                            label = { Text(fuelLabel(fuel, second)) }, modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                if (f.secondFuel != null) Text(
                    stringResource(if (f.hasBothFuels) R.string.dual_locked else R.string.dual_vehicle_hint),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                NumberField(
                    f.startOdo, { vm.update(f.copy(startOdo = it)) }, stringResource(R.string.main_vehicle_odo), Modifier.fillMaxWidth(),
                    suffix = app.fuellog.domain.Units.distLabel,
                    supporting = if (f.showErrors && f.startOdoError) stringResource(R.string.main_vehicle_odo_error)
                    else stringResource(R.string.main_vehicle_odo_hint),
                    isError = f.showErrors && f.startOdoError,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    NumberField(
                        f.tank, { vm.update(f.copy(tank = it)) }, stringResource(if (f.secondFuel != null) R.string.dual_petrol_tank else R.string.main_vehicle_tank), Modifier.weight(1f),
                        suffix = if (f.fuelType == FuelType.CNG) f.fuelType.unit else app.fuellog.domain.Units.volLabel, supporting = if (f.tankError) stringResource(R.string.main_vehicle_check_this) else stringResource(R.string.main_vehicle_optional),
                        isError = f.showErrors && f.tankError,
                    )
                    NumberField(
                        f.reserve, { vm.update(f.copy(reserve = it)) }, stringResource(R.string.main_vehicle_reserve), Modifier.weight(1f),
                        suffix = if (f.fuelType == FuelType.CNG) f.fuelType.unit else app.fuellog.domain.Units.volLabel, supporting = if (f.reserveError) stringResource(R.string.main_vehicle_reserve_error) else stringResource(R.string.main_vehicle_optional),
                        isError = f.showErrors && f.reserveError,
                    )
                }
                Text(stringResource(R.string.main_vehicle_tank_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Label(stringResource(R.string.main_vehicle_bought))
                val pd = f.purchaseDate
                if (pd == null) {
                    app.fuellog.ui.theme.GlassButton(
                        onClick = { vm.update(f.copy(purchaseDate = System.currentTimeMillis())) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text(stringResource(R.string.main_vehicle_bought_add)) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        app.fuellog.ui.common.DateButton(pd, { vm.update(f.copy(purchaseDate = it)) }, Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { vm.update(f.copy(purchaseDate = null)) }, modifier = Modifier.height(48.dp)) {
                            Text(stringResource(R.string.photo_remove))
                        }
                    }
                }
                Text(stringResource(R.string.main_vehicle_bought_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                if (f.secondFuel != null) NumberField(
                    f.cng, { vm.update(f.copy(cng = it)) }, stringResource(R.string.dual_cylinder), Modifier.fillMaxWidth(),
                    suffix = "kg", supporting = stringResource(if (f.cngError) R.string.main_vehicle_check_this else R.string.dual_cylinder_hint),
                    isError = f.showErrors && f.cngError,
                )

                Label(stringResource(R.string.main_vehicle_colour))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    (0 until VEHICLE_COLOR_COUNT).forEach { i -> Swatch(vehicleColor(i), i == f.colorIndex) { vm.update(f.copy(colorIndex = i)) } }
                }

                Spacer(Modifier.height(8.dp))
                Button(onClick = { if (vm.save()) haptics.confirm() else haptics.reject() }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.action_save)) }

                f.original?.let { v ->
                    app.fuellog.ui.common.HoldToConfirm(
                        stringResource(if (v.archived) R.string.main_vehicle_restore else R.string.main_vehicle_archive),
                        { vm.toggleArchive() }, Modifier.fillMaxWidth(), tone = app.fuellog.ui.common.HoldTone.Glass,
                    )
                    if (!v.archived) {
                        Text(
                            stringResource(R.string.main_vehicle_archive_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Swatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .padding(8.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.main_vehicle_selected), tint = if (color.luminance() > 0.4f) Color(0xFF1A1A1A) else Color.White, modifier = Modifier.size(20.dp))
    }
}
