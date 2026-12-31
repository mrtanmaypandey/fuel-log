package app.fuellog.ui.reminders

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.R
import app.fuellog.data.DocumentType
import app.fuellog.data.Reminder
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleDocument
import app.fuellog.domain.ReminderTemplate
import app.fuellog.domain.Reminders
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.DateButton
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.repo
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

// ---------------- Service reminder ----------------

data class ReminderForm(
    val loaded: Boolean = false,
    val vehicle: Vehicle? = null,
    val original: Reminder? = null,
    val templates: List<ReminderTemplate> = emptyList(),
    val title: String = "",
    val km: String = "",
    val months: String = "",
    val lastOdo: String = "",
    val lastDate: Long = System.currentTimeMillis(),
    val showErrors: Boolean = false,
    val done: Boolean = false,
) {
    val titleError get() = title.isBlank()
    val kmValue get() = Fmt.parseDist(km)?.takeIf { it > 0 }
    val monthsValue get() = months.trim().toIntOrNull()?.takeIf { it > 0 }
    val intervalError get() = kmValue == null && monthsValue == null
    val lastOdoError get() = Fmt.parse(lastOdo) == null
    val valid get() = !titleError && !intervalError && !lastOdoError
}

class ReminderEditViewModel(private val repo: Repository, private val vehicleId: String, private val id: String?) : ViewModel() {
    var form by mutableStateOf(ReminderForm())
        private set

    init {
        viewModelScope.launch {
            val v = repo.vehicle(vehicleId) ?: run { form = form.copy(done = true); return@launch }
            val r = id?.let { repo.reminder(it) }
            val odo = repo.currentOdometer(v)
            form = if (r == null) {
                ReminderForm(loaded = true, vehicle = v, templates = Reminders.templates(v.type), lastOdo = Fmt.inputDist(odo, 1))
            } else {
                ReminderForm(
                    loaded = true, vehicle = v, original = r, title = r.title,
                    km = r.intervalKm?.let { Fmt.inputDist(it, 0) } ?: "", months = r.intervalMonths?.toString() ?: "",
                    lastOdo = Fmt.inputDist(r.lastDoneOdometer, 1), lastDate = r.lastDoneDate,
                )
            }
        }
    }

    fun update(f: ReminderForm) { form = f }

    fun apply(t: ReminderTemplate, title: String) {
        form = form.copy(title = title, km = t.intervalKm?.let { Fmt.inputDist(it, 0) } ?: "", months = t.intervalMonths?.toString() ?: "")
    }

    fun save(): Boolean {
        val f = form
        val v = f.vehicle ?: return false
        if (!f.valid) { form = f.copy(showErrors = true); return false }
        val base = f.original ?: Reminder(
            id = "", vehicleId = v.id, title = "", intervalKm = null, intervalMonths = null,
            lastDoneOdometer = 0.0, lastDoneDate = 0, createdAt = 0, updatedAt = 0, deviceId = "",
        )
        viewModelScope.launch {
            repo.saveReminder(
                base.copy(
                    title = f.title.trim(), intervalKm = f.kmValue, intervalMonths = f.monthsValue,
                    lastDoneOdometer = Fmt.parseDist(f.lastOdo)!!, lastDoneDate = f.lastDate,
                )
            )
            form = form.copy(done = true)
        }
        return true
    }

    fun delete() {
        val r = form.original ?: return
        viewModelScope.launch { repo.deleteReminder(r); form = form.copy(done = true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderEditScreen(vehicleId: String, reminderId: String?, onDone: () -> Unit) {
    val repository = repo()
    val vm: ReminderEditViewModel = viewModel { ReminderEditViewModel(repository, vehicleId, reminderId) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val f = vm.form
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.done) { if (f.done) onDone() }
    RequestNotificationPermission()

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(stringResource(if (reminderId == null) R.string.rem_edit_add_title else R.string.rem_edit_title), onDone) {
                if (f.original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.rem_delete_reminder_cd)) }
            }
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (f.templates.isNotEmpty()) {
                    Text(stringResource(R.string.rem_suggestions, f.vehicle?.type?.let { stringResource(it.labelRes) }?.lowercase().orEmpty()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        f.templates.forEach { t ->
                            val tplTitle = stringResource(t.titleRes)
                            SuggestionChip(onClick = { vm.apply(t, tplTitle) }, label = { Text(tplTitle) }, modifier = Modifier.height(48.dp))
                        }
                    }
                    Text(
                        stringResource(R.string.rem_suggestions_note),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.title, onValueChange = { vm.update(f.copy(title = it)) },
                    label = { Text(stringResource(R.string.rem_field_what)) }, placeholder = { Text(stringResource(R.string.rem_field_what_hint)) }, singleLine = true,
                    isError = f.showErrors && f.titleError,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.rem_repeat_every), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    NumberField(f.km, { vm.update(f.copy(km = it)) }, stringResource(R.string.rem_field_distance), Modifier.weight(1f), suffix = app.fuellog.domain.Units.distLabel, isError = f.showErrors && f.intervalError)
                    NumberField(f.months, { vm.update(f.copy(months = it.filter(Char::isDigit))) }, stringResource(R.string.rem_field_time), Modifier.weight(1f), suffix = stringResource(R.string.rem_unit_months), isError = f.showErrors && f.intervalError)
                }
                Text(
                    stringResource(if (f.showErrors && f.intervalError) R.string.rem_interval_error else R.string.rem_interval_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (f.showErrors && f.intervalError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.rem_last_done), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                NumberField(f.lastOdo, { vm.update(f.copy(lastOdo = it)) }, stringResource(R.string.rem_last_odometer), Modifier.fillMaxWidth(), suffix = app.fuellog.domain.Units.distLabel, isError = f.showErrors && f.lastOdoError)
                DateButton(f.lastDate, { vm.update(f.copy(lastDate = it)) }, Modifier.fillMaxWidth(), label = stringResource(R.string.rem_date_on))
                Button(onClick = { if (vm.save()) haptics.confirm() else haptics.reject() }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
    if (confirmDelete) DeleteDialog(stringResource(R.string.rem_delete_reminder_q), { confirmDelete = false }) { confirmDelete = false; vm.delete() }
}

// ---------------- Document ----------------

data class DocumentForm(
    val loaded: Boolean = false,
    val original: VehicleDocument? = null,
    val type: DocumentType = DocumentType.INSURANCE,
    val customName: String = "",
    val expiry: Long = LocalDate.now().plusYears(1).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    val note: String = "",
    val done: Boolean = false,
)

class DocumentEditViewModel(private val repo: Repository, private val vehicleId: String, private val id: String?) : ViewModel() {
    var form by mutableStateOf(DocumentForm())
        private set

    init {
        viewModelScope.launch {
            val d = id?.let { repo.document(it) }
            form = if (d == null) DocumentForm(loaded = true)
            else DocumentForm(true, d, d.type, d.customName ?: "", d.expiryDate, d.note ?: "")
        }
    }

    fun update(f: DocumentForm) { form = f }

    fun save(): Boolean {
        val f = form
        val base = f.original ?: VehicleDocument(
            id = "", vehicleId = vehicleId, type = f.type, customName = null, expiryDate = 0, note = null,
            createdAt = 0, updatedAt = 0, deviceId = "",
        )
        viewModelScope.launch {
            repo.saveDocument(
                base.copy(
                    type = f.type, customName = f.customName.trim().ifEmpty { null }.takeIf { f.type == DocumentType.OTHER },
                    expiryDate = f.expiry, note = f.note.trim().ifEmpty { null },
                )
            )
            form = form.copy(done = true)
        }
        return true
    }

    fun delete() {
        val d = form.original ?: return
        viewModelScope.launch { repo.deleteDocument(d); form = form.copy(done = true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentEditScreen(vehicleId: String, documentId: String?, onDone: () -> Unit) {
    val repository = repo()
    val vm: DocumentEditViewModel = viewModel { DocumentEditViewModel(repository, vehicleId, documentId) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val f = vm.form
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(f.done) { if (f.done) onDone() }
    RequestNotificationPermission()

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(stringResource(if (documentId == null) R.string.rem_doc_add_title else R.string.rem_doc_edit_title), onDone) {
                if (f.original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.rem_delete_document_cd)) }
            }
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Centered(Modifier.padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.rem_field_type), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DocumentType.entries.forEach { t ->
                        FilterChip(selected = f.type == t, onClick = { vm.update(f.copy(type = t)) }, label = { Text(stringResource(t.labelRes)) }, modifier = Modifier.height(48.dp))
                    }
                }
                if (f.type == DocumentType.OTHER) {
                    OutlinedTextField(
                        colors = app.fuellog.ui.theme.glassFieldColors(),
                        value = f.customName, onValueChange = { vm.update(f.copy(customName = it)) },
                        label = { Text(stringResource(R.string.rem_field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }
                DateButton(f.expiry, { vm.update(f.copy(expiry = it)) }, Modifier.fillMaxWidth(), label = stringResource(R.string.rem_date_expires))
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = f.note, onValueChange = { vm.update(f.copy(note = it)) },
                    label = { Text(stringResource(R.string.rem_field_note)) }, placeholder = { Text(stringResource(R.string.rem_field_note_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { if (vm.save()) haptics.confirm() else haptics.reject() }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
    if (confirmDelete) DeleteDialog(stringResource(R.string.rem_delete_document_q), { confirmDelete = false }) { confirmDelete = false; vm.delete() }
}

@Composable
private fun DeleteDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
confirmButton = { app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.action_delete), { onConfirm() }, Modifier.widthIn(min = 176.dp), tone = app.fuellog.ui.common.HoldTone.Danger) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Asks for notification permission on Android 13+ the first time a reminder screen opens. */
@Composable
fun RequestNotificationPermission() {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(Unit) {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
}
