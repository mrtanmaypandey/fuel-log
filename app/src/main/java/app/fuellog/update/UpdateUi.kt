package app.fuellog.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fuellog.R
import app.fuellog.ui.theme.GlassButton
import kotlinx.coroutines.launch

/** Looks for a newer version once a day when the app opens, and asks with a pop-up if there is one. */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    // The pop-up follows one update from "available" until Android takes over; closed, it stays closed.
    var shown by remember { mutableStateOf<String?>(null) }
    var closed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Updater.checkIfDue(ctx) }
    val s = state
    if (s is UpdateState.Available && shown == null && !closed && !Updater.snoozed(ctx, s.release)) shown = s.release.version
    if (shown == null || closed) return
    val release = when (s) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Installing -> s.release
        is UpdateState.Failed -> s.release
        else -> null
    } ?: return
    UpdateDialog(
        s, release,
        onUpdate = { scope.launch { Updater.install(ctx, release) } },
        onLater = { Updater.later(ctx, release); closed = true },
        onClose = { closed = true },
    )
}

@Composable
private fun UpdateDialog(s: UpdateState, r: Release, onUpdate: () -> Unit, onLater: () -> Unit, onClose: () -> Unit) {
    val busy = s is UpdateState.Downloading
    AlertDialog(
        onDismissRequest = { if (!busy) onLater() },
        title = { Text(stringResource(R.string.update_title, r.version)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.update_you_have, Updater.current),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    r.notes.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                }
                UpdateProgress(s)
            }
        },
        confirmButton = {
            when (s) {
                is UpdateState.Downloading -> {}
                else -> androidx.compose.material3.Button(onClick = onUpdate, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(when (s) { is UpdateState.Failed -> R.string.update_try_again; is UpdateState.Installing -> R.string.update_install; else -> R.string.update_now }))
                }
            }
        },
        dismissButton = {
            if (s is UpdateState.Installing) TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.update_close)) }
            else if (!busy) TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.update_later)) }
        },
    )
}

/** The download bar, Android's turn, or what went wrong. Shared by the pop-up and Settings. */
@Composable
fun UpdateProgress(s: UpdateState) {
    when (s) {
        is UpdateState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp))
            Text(stringResource(R.string.update_downloading, s.percent), style = MaterialTheme.typography.bodySmall)
        }
        is UpdateState.Installing -> Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.bodySmall)
        is UpdateState.Failed -> Text(
            stringResource(
                when (s.reason) {
                    UpdateState.Reason.NoInternet -> R.string.update_failed_internet
                    UpdateState.Reason.Storage -> R.string.update_failed_storage
                    UpdateState.Reason.Refused -> R.string.update_failed_refused
                },
            ),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        else -> {}
    }
}

/** Settings: the version, a button to look now or update, and whether to look by itself. */
@Composable
fun UpdateSection(switchRow: @Composable (title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Updater.state.collectAsStateWithLifecycle()
    var auto by remember { mutableStateOf(Updater.autoCheck(ctx)) }
    val st = s
    val release = when (st) {
        is UpdateState.Available -> st.release
        is UpdateState.Failed -> st.release
        is UpdateState.Installing -> st.release
        else -> null
    }
    Text(
        when (st) {
            is UpdateState.Checking -> stringResource(R.string.update_checking)
            is UpdateState.UpToDate -> stringResource(R.string.update_newest, Updater.current)
            is UpdateState.Available -> stringResource(R.string.update_available, st.release.version, Updater.current)
            is UpdateState.Downloading -> stringResource(R.string.update_available, st.release.version, Updater.current)
            is UpdateState.Installing -> stringResource(R.string.update_available, st.release.version, Updater.current)
            else -> stringResource(R.string.update_version, Updater.current)
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    if (st is UpdateState.Available) st.release.notes.forEach {
        Text("•  $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    UpdateProgress(st)
    Row {
        val busy = st is UpdateState.Checking || st is UpdateState.Downloading
        GlassButton(
            onClick = { scope.launch { if (release != null) Updater.install(ctx, release) else Updater.check(ctx) } },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(
                stringResource(
                    when {
                        st is UpdateState.Installing -> R.string.update_install
                        release != null -> R.string.update_to
                        else -> R.string.update_check
                    },
                    release?.version ?: "",
                ),
            )
        }
    }
    switchRow(stringResource(R.string.update_auto), stringResource(R.string.update_auto_desc), auto) {
        auto = it; Updater.setAutoCheck(ctx, it)
    }
}
