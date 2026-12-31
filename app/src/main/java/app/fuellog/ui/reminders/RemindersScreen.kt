package app.fuellog.ui.reminders

import app.fuellog.ui.theme.GlassCard
import app.fuellog.domain.Parts
import app.fuellog.data.Part
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.R
import app.fuellog.data.DocumentType
import app.fuellog.data.Reminder
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleDocument
import app.fuellog.data.displayName
import app.fuellog.domain.DocumentState
import app.fuellog.domain.DueStatus
import app.fuellog.domain.ReminderState
import app.fuellog.domain.Reminders
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.DateButton
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.localized
import app.fuellog.ui.common.NumberField
import app.fuellog.ui.common.repo
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Status colours (fixed, never themed); always shown with an icon and a word, never colour alone. */
object StatusColors {
    val good = Color(0xFF0AAC23)
    val warning = Color(0xFFFBB315)
    val critical = Color(0xFFDC3C3D)
    fun of(s: DueStatus) = when (s) { DueStatus.OK -> good; DueStatus.DUE_SOON -> warning; DueStatus.OVERDUE -> critical }
}

@Composable
fun StatusLabel(status: DueStatus, okText: String? = null) {
    val (icon, text) = when (status) {
        DueStatus.OK -> Icons.Default.CheckCircle to (okText ?: stringResource(R.string.rem_status_ok))
        DueStatus.DUE_SOON -> Icons.Default.Notifications to stringResource(R.string.rem_status_due_soon)
        DueStatus.OVERDUE -> Icons.Default.Warning to stringResource(R.string.rem_status_overdue)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = StatusColors.of(status), modifier = Modifier.size(16.dp))
        Spacer(Modifier.size(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

data class ReminderItem(val reminder: Reminder, val state: ReminderState)
data class DocumentItem(val document: VehicleDocument, val state: DocumentState)

data class RemindersState(
    val loaded: Boolean = false,
    val vehicle: Vehicle? = null,
    val odometer: Double = 0.0,
    val reminders: List<ReminderItem> = emptyList(),
    val documents: List<DocumentItem> = emptyList(),
    /** Parts still fitted, most worn first. */
    val parts: List<PartItem> = emptyList(),
    val replacedParts: List<Part> = emptyList(),
)

/** Live latest odometer: the highest reading from refuels, expenses or the vehicle's start. */
fun Repository.currentOdometerFlow(vehicleId: String): Flow<Double?> =
    combine(vehicles(), entries(vehicleId), expenses(vehicleId), readings()) { vs, entries, expenses, readings ->
        val v = vs.firstOrNull { it.id == vehicleId } ?: return@combine null
        maxOf(
            v.startOdometer, entries.maxOfOrNull { it.odometer } ?: 0.0, expenses.mapNotNull { it.odometer }.maxOrNull() ?: 0.0,
            readings.filter { it.vehicleId == vehicleId }.maxOfOrNull { it.odometer } ?: 0.0,
        )
    }

fun remindersFor(repo: Repository, vehicleId: String): Flow<RemindersState> =
    combine(repo.vehicles(), repo.currentOdometerFlow(vehicleId), repo.reminders(), repo.documents(), repo.parts()) { vs, odo, rs, ds, ps ->
        val v = vs.firstOrNull { it.id == vehicleId }
        if (v == null || odo == null) return@combine RemindersState(loaded = true)
        val today = LocalDate.now()
        val order = compareBy<DueStatus> { when (it) { DueStatus.OVERDUE -> 0; DueStatus.DUE_SOON -> 1; DueStatus.OK -> 2 } }
        RemindersState(
            loaded = true, vehicle = v, odometer = odo,
            reminders = rs.filter { it.vehicleId == vehicleId }.map { ReminderItem(it, Reminders.state(it, odo, today)) }
                .sortedWith(compareBy(order) { it.state.status }),
            documents = ds.filter { it.vehicleId == vehicleId }.map { DocumentItem(it, Reminders.documentState(it, today)) },
            parts = Parts.current(ps, vehicleId).map { PartItem(it, Parts.state(it, odo, today)) }
                .sortedWith(compareBy(order) { p: PartItem -> p.state.status }.thenByDescending { it.state.used ?: -1.0 }),
            replacedParts = ps.filter { it.vehicleId == vehicleId && it.replacedAt != null }.sortedByDescending { it.replacedAt },
        )
    }

class RemindersViewModel(private val repo: Repository, vehicleId: String) : ViewModel() {
    val state: StateFlow<RemindersState> = remindersFor(repo, vehicleId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RemindersState())

    fun markDone(r: Reminder, odometer: Double, date: Long) {
        viewModelScope.launch { repo.saveReminder(r.copy(lastDoneOdometer = odometer, lastDoneDate = date)) }
    }

    fun undoDone(original: Reminder) {
        viewModelScope.launch { repo.saveReminder(original) }
    }
}

@Composable
fun RemindersScreen(
    vehicleId: String,
    onBack: () -> Unit,
    onAddReminder: () -> Unit,
    onEditReminder: (String) -> Unit,
    onAddDocument: () -> Unit,
    onEditDocument: (String) -> Unit,
    onLogCost: (title: String, odometer: Double) -> Unit,
    onAddPart: () -> Unit,
    onEditPart: (String) -> Unit,
) {
    val repository = repo()
    val vm: RemindersViewModel = viewModel { RemindersViewModel(repository, vehicleId) }
    val s by vm.state.collectAsStateWithLifecycle()
    var marking by remember { mutableStateOf<Reminder?>(null) }
    val haptics = app.fuellog.ui.common.rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val screenTitle = s.vehicle?.let { stringResource(R.string.rem_screen_title_vehicle, it.name) } ?: stringResource(R.string.rem_screen_title)

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = { BackTopBar(screenTitle, onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!s.loaded || s.vehicle == null) return@Scaffold
        Centered(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                item { SectionHeader(stringResource(R.string.rem_section_service), stringResource(R.string.rem_current_reading, Fmt.km(s.odometer))) }
                if (s.reminders.isEmpty()) item { Hint(app.fuellog.domain.Units.swap(stringResource(R.string.rem_empty_service))) }
                items(s.reminders, key = { it.reminder.id }) { item ->
                    ReminderCard(item, onClick = { onEditReminder(item.reminder.id) }, onMarkDone = { marking = item.reminder })
                }
                item { AddButton(stringResource(R.string.rem_add_service), onAddReminder) }

                item { SectionHeader(stringResource(R.string.rem_section_documents), stringResource(R.string.rem_documents_subtitle)) }
                if (s.documents.isEmpty()) item { Hint(stringResource(R.string.rem_empty_documents)) }
                items(s.documents, key = { it.document.id }) { item ->
                    DocumentCard(item, onClick = { onEditDocument(item.document.id) })
                }
                item { AddButton(stringResource(R.string.rem_add_document), onAddDocument) }

                item { SectionHeader(stringResource(R.string.part_section), stringResource(R.string.part_section_subtitle)) }
                if (s.parts.isEmpty()) item { Hint(stringResource(R.string.part_empty)) }
                items(s.parts, key = { it.part.id }) { item -> PartCard(item) { onEditPart(item.part.id) } }
                item { AddButton(stringResource(R.string.part_add), onAddPart) }
                if (s.replacedParts.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.part_replaced_earlier), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
                    }
                    items(s.replacedParts, key = { it.id }) { p ->
                        val c = LocalContext.current
                        Text(
                            stringResource(R.string.part_replaced_line, partName(c, p), Fmt.date(p.fittedDate), Fmt.date(p.replacedAt!!)) +
                                (p.brand?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().clickable { onEditPart(p.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    marking?.let { r ->
        MarkDoneDialog(
            reminder = r, currentOdometer = s.odometer,
            onDismiss = { marking = null },
            onConfirm = { odo, date ->
                marking = null
                haptics.confirm()
                vm.markDone(r, odo, date)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(context.localized().getString(R.string.rem_marked_done, r.title), actionLabel = context.localized().getString(R.string.rem_log_cost), duration = SnackbarDuration.Long)
                    if (result == SnackbarResult.ActionPerformed) onLogCost(r.title, odo)
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}

@Composable
private fun AddButton(text: String, onClick: () -> Unit) {
    app.fuellog.ui.theme.GlassButton(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(48.dp)) {
        Icon(Icons.Default.Add, contentDescription = null)
        Spacer(Modifier.size(8.dp))
        Text(text)
    }
}

/** Needs a Context (pass a localized one) because it is also called from non-Compose code. */
fun reminderDueText(context: Context, st: ReminderState): String {
    val c = context.localized()
    val parts = mutableListOf<String>()
    st.kmLeft?.let { left ->
        parts += if (left > 0) c.getString(R.string.rem_in_km, Fmt.kmWhole(left)) else c.getString(R.string.rem_km_ago, Fmt.kmWhole(abs(left)))
    }
    st.daysLeft?.let { d ->
        parts += when {
            d > 1 -> c.resources.getQuantityString(R.plurals.rem_in_days, d.toInt(), d.toInt())
            d == 1L -> c.getString(R.string.rem_tomorrow)
            d == 0L -> c.getString(R.string.rem_today)
            else -> c.resources.getQuantityString(R.plurals.rem_days_ago, abs(d).toInt(), abs(d).toInt())
        }
    }
    val overdue = st.status == DueStatus.OVERDUE
    return when (parts.size) {
        0 -> c.getString(R.string.rem_no_interval)
        1 -> c.getString(if (overdue) R.string.rem_was_due_one else R.string.rem_due_one, parts[0])
        else -> c.getString(if (overdue) R.string.rem_was_due_two else R.string.rem_due_two, parts[0], parts[1])
    }
}

@Composable
private fun ReminderCard(item: ReminderItem, onClick: () -> Unit, onMarkDone: () -> Unit) {
    val r = item.reminder
    val st = item.state
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusLabel(st.status)
                Spacer(Modifier.size(8.dp))
            }
            Text(reminderDueText(LocalContext.current, st), style = MaterialTheme.typography.bodyMedium)
            Text(
                listOfNotNull(
                    st.dueOdometer?.let { stringResource(R.string.rem_card_at, Fmt.kmWhole(it)) },
                    st.dueDate?.let { stringResource(R.string.rem_card_by, Fmt.date(it.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())) },
                    stringResource(R.string.rem_card_last_done, Fmt.kmWhole(r.lastDoneOdometer), Fmt.date(r.lastDoneDate)),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            // Meter: share of the interval used, coloured by status; the track is a lighter step.
            val color = StatusColors.of(st.status)
            LinearProgressIndicator(
                progress = { st.used.toFloat().coerceIn(0f, 1f) },
                color = color,
                trackColor = color.copy(alpha = 0.2f),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(8.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onMarkDone) { Text(stringResource(R.string.rem_mark_done)) }
            }
        }
    }
}

@Composable
private fun DocumentCard(item: DocumentItem, onClick: () -> Unit) {
    val d = item.document
    val days = item.state.daysLeft
    GlassCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (d.type == DocumentType.OTHER) d.customName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.rem_document_default_name)
                    else stringResource(d.type.labelRes),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when {
                        days < 0 -> pluralStringResource(R.plurals.rem_doc_expired, abs(days).toInt(), abs(days).toInt(), Fmt.date(d.expiryDate))
                        days == 0L -> stringResource(R.string.rem_doc_expires_today)
                        else -> pluralStringResource(R.plurals.rem_doc_expires_in, days.toInt(), days.toInt(), Fmt.date(d.expiryDate))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusLabel(item.state.status, okText = stringResource(R.string.rem_status_valid))
        }
    }
}

@Composable
private fun MarkDoneDialog(reminder: Reminder, currentOdometer: Double, onDismiss: () -> Unit, onConfirm: (Double, Long) -> Unit) {
    var odo by remember { mutableStateOf(Fmt.inputDist(currentOdometer, 1)) }
    var date by remember { mutableStateOf(System.currentTimeMillis()) }
    val parsed = Fmt.parseDist(odo)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rem_mark_done_title, reminder.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.rem_mark_done_body), style = MaterialTheme.typography.bodyMedium)
                NumberField(odo, { odo = it }, stringResource(R.string.rem_odometer_when_done), Modifier.fillMaxWidth(), suffix = app.fuellog.domain.Units.distLabel, isError = parsed == null)
                DateButton(date, { date = it }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { onConfirm(parsed!!, date) }) { Text(stringResource(R.string.rem_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
