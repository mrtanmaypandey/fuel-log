package app.fuellog.ui.reminders

import androidx.compose.foundation.layout.widthIn
import app.fuellog.ui.theme.GlassCard
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.R
import app.fuellog.data.Part
import app.fuellog.data.PartKind
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.domain.DueStatus
import app.fuellog.domain.PartState
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.DateButton
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.PhotoField
import app.fuellog.ui.common.Photos
import app.fuellog.ui.common.localized
import app.fuellog.ui.common.repo
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

data class PartItem(val part: Part, val state: PartState)

/** Name to show: the custom name for "Other", else the kind. */
fun partName(c: Context, p: Part): String =
    if (p.kind == PartKind.OTHER) p.customName?.takeIf { it.isNotBlank() } ?: c.localized().getString(R.string.part_other)
    else c.localized().getString(p.kind.labelRes)

/** "8 months" or "2 yr 3 mo". */
fun ageText(c: Context, days: Long): String {
    val r = c.localized()
    val months = (days / 30.4375).toLong()
    return when {
        months < 1 -> r.getString(R.string.part_age_new)
        months < 12 -> r.getString(R.string.part_age_months, months)
        else -> r.getString(R.string.part_age_years, months / 12, months % 12)
    }
}

/** "Warranty until 3 Mar 2027 (71 days left)" / "Warranty ended on …". Null without a warranty. */
fun warrantyText(c: Context, p: Part, s: PartState): String? {
    val until = p.warrantyUntil ?: return null
    val d = s.warrantyDaysLeft ?: return null
    val r = c.localized()
    return when {
        d < 0 -> r.getString(R.string.part_warranty_ended, Fmt.date(until))
        d == 0L -> r.getString(R.string.part_warranty_today)
        d > 60 -> r.getString(R.string.part_warranty_until_date, Fmt.date(until))
        else -> r.resources.getQuantityString(R.plurals.part_warranty_left, d.toInt(), Fmt.date(until), d.toInt())
    }
}

/** "Change in about 3,000 km or 8 months" / "Past its usual life". */
fun partLifeText(c: Context, s: PartState): String? {
    val r = c.localized()
    if (s.used == null) return null
    if (s.status == DueStatus.OVERDUE) return r.getString(R.string.part_past_life)
    val parts = listOfNotNull(
        s.kmLeft?.takeIf { it > 0 }?.let { Fmt.kmWhole(it) },
        s.monthsLeft?.takeIf { it > 0 }?.let { m ->
            val n = m.roundToLong().coerceAtLeast(1)
            r.resources.getQuantityString(R.plurals.part_months, n.toInt(), n.toInt())
        },
    )
    return when (parts.size) {
        0 -> null
        1 -> r.getString(R.string.part_change_in_one, parts[0])
        else -> r.getString(R.string.part_change_in_two, parts[0], parts[1])
    }
}

@Composable
fun PartCard(item: PartItem, onClick: () -> Unit) {
    val c = LocalContext.current
    val p = item.part
    val s = item.state
    val warrantySoon = s.warrantyDaysLeft?.let { it in 0..30 } == true
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(partName(c, p), style = MaterialTheme.typography.titleMedium)
                    p.brand?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (s.used != null) StatusLabel(s.status, okText = stringResource(R.string.part_status_good))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    stringResource(R.string.part_fitted_ago, ageText(c, s.ageDays)),
                    s.ageKm?.let { stringResource(R.string.part_driven, Fmt.kmWhole(it)) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            partLifeText(c, s)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            warrantyText(c, p, s)?.let {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (warrantySoon) { StatusLabel(DueStatus.DUE_SOON); Spacer(Modifier.size(8.dp)) }
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            s.used?.let { used ->
                Spacer(Modifier.height(8.dp))
                val color = StatusColors.of(s.status)
                LinearProgressIndicator(
                    progress = { used.toFloat().coerceIn(0f, 1f) },
                    color = color, trackColor = color.copy(alpha = 0.2f), strokeCap = StrokeCap.Round,
                    gapSize = 0.dp, drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                )
            }
        }
    }
}

// ---------------- Edit / add / replace ----------------

data class PartForm(
    val loaded: Boolean = false,
    val vehicle: Vehicle? = null,
    /** The part being edited, or the old part being replaced when [replacing]. */
    val original: Part? = null,
    val replacing: Boolean = false,
    val kind: PartKind = PartKind.BATTERY,
    val customName: String = "",
    val brand: String = "",
    val fitted: Long = System.currentTimeMillis(),
    val fittedOdo: String = "",
    val lifeKm: String = "",
    val lifeMonths: String = "",
    val warranty: Long? = null,
    val note: String = "",
    val photo: String? = null,
    val currentOdo: Double = 0.0,
    val showErrors: Boolean = false,
    val done: Boolean = false,
) {
    val odoError get() = fittedOdo.isNotBlank() && (Fmt.parseDist(fittedOdo)?.let { it < 0 || it > currentOdo + 1 } ?: true)
    val nameError get() = kind == PartKind.OTHER && customName.isBlank()
    val valid get() = !odoError && !nameError
}

class PartEditViewModel(
    private val app: android.app.Application, private val repo: Repository, private val vehicleId: String,
    private val id: String?, replace: Boolean,
) : ViewModel() {
    var form by mutableStateOf(PartForm())
        private set
    private val added = mutableListOf<String>()
    private var saved = false

    init {
        viewModelScope.launch {
            val v = repo.vehicle(vehicleId) ?: run { form = form.copy(done = true); return@launch }
            val odo = repo.currentOdometer(v)
            val p = id?.let { repo.part(it) }
            form = when {
                p == null -> defaults(PartForm(loaded = true, vehicle = v, currentOdo = odo, fittedOdo = Fmt.inputDist(odo, 0)), PartKind.BATTERY, v)
                replace -> PartForm(
                    loaded = true, vehicle = v, original = p, replacing = true, kind = p.kind, customName = p.customName ?: "",
                    fittedOdo = Fmt.inputDist(odo, 0), lifeKm = p.lifeKm?.let { Fmt.inputDist(it, 0) } ?: "",
                    lifeMonths = p.lifeMonths?.toString() ?: "", currentOdo = odo,
                )
                else -> PartForm(
                    loaded = true, vehicle = v, original = p, kind = p.kind, customName = p.customName ?: "", brand = p.brand ?: "",
                    fitted = p.fittedDate, fittedOdo = p.fittedOdometer?.let { Fmt.inputDist(it, 0) } ?: "",
                    lifeKm = p.lifeKm?.let { Fmt.inputDist(it, 0) } ?: "", lifeMonths = p.lifeMonths?.toString() ?: "",
                    warranty = p.warrantyUntil, note = p.note ?: "", photo = p.photo, currentOdo = odo,
                )
            }
        }
    }

    private fun defaults(f: PartForm, k: PartKind, v: Vehicle) = f.copy(
        kind = k,
        lifeKm = k.lifeKm(v.type)?.let { Fmt.inputDist(it.toDouble(), 0) } ?: "",
        lifeMonths = k.lifeMonths(v.type)?.toString() ?: "",
    )

    fun update(f: PartForm) { form = f }

    fun setKind(k: PartKind) {
        val v = form.vehicle ?: return
        // New parts take the typical life for the kind; an existing one keeps what the owner set.
        form = if (form.original == null) defaults(form, k, v) else form.copy(kind = k)
    }

    fun setPhoto(name: String?) { name?.let { added += it }; form = form.copy(photo = name) }

    override fun onCleared() {
        val keep = if (saved) form.photo else form.original?.photo.takeIf { !form.replacing }
        (added - setOfNotNull(keep)).forEach { Photos.delete(app, it) }
        if (saved && !form.replacing) form.original?.photo?.takeIf { it != keep }?.let { Photos.delete(app, it) }
    }

    fun save(): Boolean {
        val f = form
        val v = f.vehicle ?: return false
        if (!f.valid) { form = f.copy(showErrors = true); return false }
        val fields = Part(
            id = if (f.replacing) "" else f.original?.id ?: "", vehicleId = v.id, kind = f.kind,
            customName = f.customName.trim().ifEmpty { null }.takeIf { f.kind == PartKind.OTHER },
            brand = f.brand.trim().ifEmpty { null }, fittedDate = f.fitted, fittedOdometer = Fmt.parseDist(f.fittedOdo),
            lifeKm = Fmt.parseDist(f.lifeKm)?.takeIf { it > 0 }, lifeMonths = f.lifeMonths.trim().toIntOrNull()?.takeIf { it > 0 },
            warrantyUntil = f.warranty, note = f.note.trim().ifEmpty { null }, photo = f.photo,
            replacedAt = if (f.replacing) null else f.original?.replacedAt,
            createdAt = if (f.replacing) 0 else f.original?.createdAt ?: 0, updatedAt = 0, deviceId = "",
        )
        viewModelScope.launch {
            if (f.replacing) repo.replacePart(f.original!!, fields) else repo.savePart(fields)
            saved = true
            form = form.copy(done = true)
        }
        return true
    }

    fun delete() {
        val p = form.original ?: return
        viewModelScope.launch { repo.deletePart(p); form = form.copy(done = true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartEditScreen(vehicleId: String, partId: String?, replace: Boolean, onReplace: (String) -> Unit, onDone: () -> Unit) {
    val repository = repo()
    val context = LocalContext.current
    val vm: PartEditViewModel = viewModel { PartEditViewModel(context.applicationContext as android.app.Application, repository, vehicleId, partId, replace) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val f = vm.form
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.done) { if (f.done) onDone() }
    RequestNotificationPermission()
    val zone = ZoneId.systemDefault()

    val title = when {
        f.replacing -> stringResource(R.string.part_replace_title, f.original?.let { partName(context, it) } ?: "")
        partId == null -> stringResource(R.string.part_add_title)
        else -> stringResource(R.string.part_edit_title)
    }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(title, onDone) {
                if (f.original != null && !f.replacing) IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.part_delete_cd))
                }
            }
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        val v = f.vehicle!!
        Centered(Modifier.padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (f.replacing) {
                    Text(stringResource(R.string.part_replace_body), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(R.string.part_field_kind), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PartKind.entries.forEach { k ->
                            FilterChip(selected = f.kind == k, onClick = { vm.setKind(k) }, label = { Text(stringResource(k.labelRes)) }, modifier = Modifier.height(48.dp))
                        }
                    }
                }
                if (f.kind == PartKind.OTHER && !f.replacing) {
                    OutlinedTextField(
                        colors = app.fuellog.ui.theme.glassFieldColors(),
                        value = f.customName, onValueChange = { vm.update(f.copy(customName = it)) },
                        label = { Text(stringResource(R.string.part_field_name)) }, singleLine = true, isError = f.showErrors && f.nameError,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.brand, onValueChange = { vm.update(f.copy(brand = it)) },
                    label = { Text(stringResource(R.string.part_field_brand)) }, placeholder = { Text(stringResource(R.string.part_field_brand_hint)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
                )

                Text(stringResource(R.string.part_fitted), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                DateButton(f.fitted, { vm.update(f.copy(fitted = it)) }, Modifier.fillMaxWidth(), label = stringResource(R.string.part_fitted_on))
                if (v.purchaseDate != null && !f.replacing) {
                    SuggestionChip(
                        onClick = { vm.update(f.copy(fitted = v.purchaseDate, fittedOdo = "0")) },
                        label = { Text(stringResource(R.string.part_original, Fmt.date(v.purchaseDate))) },
                        modifier = Modifier.height(48.dp),
                    )
                }
                NumberField(
                    f.fittedOdo, { vm.update(f.copy(fittedOdo = it)) }, stringResource(R.string.part_fitted_odo), Modifier.fillMaxWidth(), suffix = app.fuellog.domain.Units.distLabel,
                    isError = f.showErrors && f.odoError,
                    supporting = stringResource(if (f.showErrors && f.odoError) R.string.part_fitted_odo_error else R.string.part_fitted_odo_hint, Fmt.kmWhole(f.currentOdo)),
                )

                Text(stringResource(R.string.part_life), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    NumberField(f.lifeKm, { vm.update(f.copy(lifeKm = it)) }, stringResource(R.string.rem_field_distance), Modifier.weight(1f), suffix = app.fuellog.domain.Units.distLabel)
                    NumberField(f.lifeMonths, { vm.update(f.copy(lifeMonths = it.filter(Char::isDigit))) }, stringResource(R.string.rem_field_time), Modifier.weight(1f), suffix = stringResource(R.string.rem_unit_months))
                }
                Text(stringResource(R.string.part_life_hint, stringResource(v.type.labelRes).lowercase()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.part_has_warranty), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = f.warranty != null,
                        onCheckedChange = { on ->
                            vm.update(f.copy(warranty = if (on) Instant.ofEpochMilli(f.fitted).atZone(zone).plusYears(1).toInstant().toEpochMilli() else null))
                        },
                    )
                }
                f.warranty?.let { w ->
                    DateButton(w, { vm.update(f.copy(warranty = it)) }, Modifier.fillMaxWidth(), label = stringResource(R.string.part_warranty_until))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 5).forEach { y ->
                            SuggestionChip(
                                onClick = { vm.update(f.copy(warranty = Instant.ofEpochMilli(f.fitted).atZone(zone).plusYears(y.toLong()).toInstant().toEpochMilli())) },
                                label = { Text(stringResource(R.string.part_years_from_fitting, y)) },
                                modifier = Modifier.height(48.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.note, onValueChange = { vm.update(f.copy(note = it)) },
                    label = { Text(stringResource(R.string.rem_field_note)) }, placeholder = { Text(stringResource(R.string.part_note_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                PhotoField(f.photo, stringResource(R.string.part_photo_label), vm::setPhoto)
                // Replacing closes the old part's record; editing changes its history. Both need a hold.
                if (f.original != null) {
                    app.fuellog.ui.common.HoldToConfirm(stringResource(if (f.replacing) R.string.part_replace_save else R.string.entry_save_changes), { vm.save() }, Modifier.fillMaxWidth())
                } else Button(onClick = { if (vm.save()) haptics.confirm() else haptics.reject() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(stringResource(R.string.action_save))
                }
                if (f.original != null && !f.replacing) {
                    app.fuellog.ui.theme.GlassButton(onClick = { onReplace(f.original.id) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.part_replace_button))
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.part_delete_q)) },
            text = { Text(stringResource(R.string.part_delete_body)) },
confirmButton = { app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.action_delete), { confirmDelete = false; vm.delete() }, Modifier.widthIn(min = 176.dp), tone = app.fuellog.ui.common.HoldTone.Danger) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
