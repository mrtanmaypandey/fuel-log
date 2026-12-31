package app.fuellog.ui.sync

import app.fuellog.ui.theme.GlassButton
import app.fuellog.ui.theme.GlassCard
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fuellog.FuelLogApp
import app.fuellog.R
import app.fuellog.data.sync.SyncProtocol
import app.fuellog.sync.PairedDevice
import app.fuellog.sync.Peer
import app.fuellog.sync.SyncStatus
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered

@Composable
fun SyncScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as FuelLogApp
    val sync = app.sync
    val paired by sync.paired.collectAsStateWithLifecycle()
    val peers by sync.peers.collectAsStateWithLifecycle()
    val status by sync.status.collectAsStateWithLifecycle()
    val code by sync.pairingCode.collectAsStateWithLifecycle()
    val onNetwork by sync.onNetwork.collectAsStateWithLifecycle()
    val myName by app.repo.prefs.deviceName.collectAsStateWithLifecycle()
    var codeFor by remember { mutableStateOf<Peer?>(null) }
    var forget by remember { mutableStateOf<PairedDevice?>(null) }

    // Stop showing the code when leaving the screen.
    DisposableEffect(Unit) { onDispose { sync.hideCode() } }

    val pairedIds = paired.map { it.id }.toSet()
    val newPeers = peers.filter { it.id !in pairedIds }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, topBar = {
        BackTopBar(stringResource(R.string.sync_title), onBack) {
            IconButton(onClick = sync::refresh) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.sync_look_again)) }
        }
    }) { padding ->
        Centered(Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.sync_intro, myName),
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                )
                val blocked by sync.blocked.collectAsStateWithLifecycle()
                if (blocked) {
                    GlassCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            stringResource(R.string.sync_blocked),
                            Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                } else if (!onNetwork) {
                    GlassCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            stringResource(R.string.sync_no_network),
                            Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
                StatusCard(status)

                Text(stringResource(R.string.sync_paired_phones), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (paired.isEmpty()) Text(stringResource(R.string.sync_none_yet), color = muted)
                paired.sortedBy { it.name }.forEach { d ->
                    val near = peers.firstOrNull { it.id == d.id }
                    PairedCard(d, near, busy = status is SyncStatus.Working, onSync = { near?.let { sync.syncWith(it) } }, onForget = { forget = d })
                }

                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.sync_pair_new), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.sync_pair_new_help),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
                if (code == null) {
                    GlassButton(onClick = sync::showCode, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.sync_show_code)) }
                } else {
                    CodeCard(code!!, onHide = sync::hideCode)
                }
                Text(stringResource(R.string.sync_nearby), Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
                if (newPeers.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.sync_looking), color = muted)
                    }
                }
                newPeers.forEach { p ->
                    GlassButton(onClick = { codeFor = p }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                        Text(stringResource(R.string.sync_pair_with, p.name), Modifier.weight(1f))
                    }
                }
            }
        }
    }

    codeFor?.let { p ->
        EnterCodeDialog(p.name, onDismiss = { codeFor = null }) { c -> codeFor = null; sync.syncWith(p, code = c) }
    }
    forget?.let { d ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text(stringResource(R.string.sync_forget_title, d.name)) },
            text = { Text(stringResource(R.string.sync_forget_body)) },
            confirmButton = { TextButton(onClick = { sync.forget(d.id); forget = null }) { Text(stringResource(R.string.sync_forget)) } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun StatusCard(status: SyncStatus) {
    val (text, color) = when (status) {
        SyncStatus.Idle -> return
        is SyncStatus.Working -> stringResource(R.string.sync_status_working, status.peerName) to MaterialTheme.colorScheme.secondaryContainer
        is SyncStatus.Done -> stringResource(R.string.sync_status_done, status.peerName, app.fuellog.ui.common.Fmt.time(status.at), status.text) to MaterialTheme.colorScheme.secondaryContainer
        is SyncStatus.Failed -> status.text to MaterialTheme.colorScheme.errorContainer
    }
    GlassCard(colors = CardDefaults.cardColors(containerColor = color), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (status is SyncStatus.Working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PairedCard(d: PairedDevice, near: Peer?, busy: Boolean, onSync: () -> Unit, onForget: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleMedium)
            val last = if (d.lastSyncAt > 0) stringResource(R.string.sync_last_synced, DateUtils.getRelativeTimeSpanString(d.lastSyncAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()) else stringResource(R.string.sync_not_synced_yet)
            Text(stringResource(if (near != null) R.string.sync_state_nearby else R.string.sync_state_not_nearby, last), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSync, enabled = near != null && !busy, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.sync_now)) }
                TextButton(onClick = onForget, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.sync_forget)) }
            }
        }
    }
}

@Composable
private fun CodeCard(code: String, onHide: () -> Unit) {
    val spaced = code.chunked(3).joinToString(" ")
    val spoken = stringResource(R.string.sync_pairing_code_spoken, code.toList().joinToString(" "))
    GlassCard(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.sync_pairing_code), Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
            Text(
                spaced, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
            Text(stringResource(R.string.sync_code_help), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onHide) { Text(stringResource(R.string.sync_stop_pairing)) }
        }
    }
}

@Composable
private fun EnterCodeDialog(name: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync_enter_title, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sync_enter_body, name))
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = code,
                    onValueChange = { v -> code = v.filter(Char::isDigit).take(SyncProtocol.CODE_LENGTH) },
                    label = { Text(stringResource(R.string.sync_code_label)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = code.length == SyncProtocol.CODE_LENGTH, onClick = { onConfirm(code) }) { Text(stringResource(R.string.sync_pair_and_sync)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
