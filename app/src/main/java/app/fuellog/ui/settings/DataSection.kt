package app.fuellog.ui.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.fuellog.FuelLogApp
import app.fuellog.R
import app.fuellog.data.BackupCodec
import app.fuellog.data.BackupData
import app.fuellog.data.BackupFormatException
import app.fuellog.data.Csv
import app.fuellog.data.SyncCrypto
import app.fuellog.data.WrongCodeException
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.localized
import app.fuellog.work.AutoBackupWorker
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the data section is waiting on or showing. */
sealed interface DataDialog {
    data object Busy : DataDialog
    data class Message(val title: String, val text: String) : DataDialog
    data class ConfirmRestore(val data: BackupData) : DataDialog
    data object AskExportCode : DataDialog
    data class AskImportCode(val bytes: ByteArray, val wrong: Boolean = false) : DataDialog
}

class DataViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as FuelLogApp).repo
    private val ctx: Context get() = getApplication()

    var dialog by mutableStateOf<DataDialog?>(null)
        private set
    var shareFile by mutableStateOf<Uri?>(null)
    var autoFolder by mutableStateOf(repo.prefs.autoBackupFolder)
        private set
    var lastAuto by mutableStateOf(repo.prefs.lastAutoBackup)
        private set

    private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String = ctx.localized().getString(id, *args)

    private fun plural(@androidx.annotation.PluralsRes id: Int, n: Int): String = ctx.localized().resources.getQuantityString(id, n, n)

    fun dismiss() { dialog = null }

    private fun run(block: suspend () -> Unit) {
        dialog = DataDialog.Busy
        viewModelScope.launch {
            try {
                block()
            } catch (e: BackupFormatException) {
                dialog = DataDialog.Message(str(R.string.settings_err_title_file), str(e.messageRes))
            } catch (e: Exception) {
                dialog = DataDialog.Message(str(R.string.settings_err_title_generic), e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun backupTo(uri: Uri) = run {
        val data = repo.snapshot()
        write(uri, BackupCodec.encode(data).toByteArray())
        dialog = DataDialog.Message(str(R.string.settings_msg_backup_saved_title), str(R.string.settings_msg_backup_saved, summary(data)))
    }

    /** A picked file can be a backup (JSON) or a sync file (encrypted); work out which. */
    fun openFile(uri: Uri) = run {
        val bytes = read(uri)
        dialog = if (SyncCrypto.isSyncFile(bytes)) DataDialog.AskImportCode(bytes)
        else DataDialog.ConfirmRestore(BackupCodec.decode(bytes.decodeToString()))
    }

    fun restore(data: BackupData, replace: Boolean) = run {
        safetyBackup()
        if (replace) {
            repo.replaceAll(data)
            dialog = DataDialog.Message(str(R.string.settings_msg_restored_title), str(R.string.settings_msg_restored, summary(data)))
        } else {
            dialog = DataDialog.Message(str(R.string.settings_msg_merged_title), repo.merge(data).describe(ctx.localized().resources))
        }
    }

    fun exportCsv(uri: Uri, expenses: Boolean) = run {
        val data = repo.snapshot()
        val vehicles = data.vehicles.associateBy { it.id }
        val text = if (expenses) Csv.expenses(data.expenses, vehicles) else Csv.refuels(data.fuelEntries, vehicles)
        // A byte-order mark so Excel opens ₹ and other non-ASCII text correctly.
        write(uri, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray())
        val count = text.trim().lines().size - 1
        dialog = DataDialog.Message(
            str(R.string.settings_msg_exported_title),
            plural(if (expenses) R.plurals.settings_msg_exported_expenses else R.plurals.settings_msg_exported_refuels, count),
        )
    }

    fun askExportCode() { dialog = DataDialog.AskExportCode }

    fun createSyncFile(code: String) = run {
        val bytes = withContext(Dispatchers.Default) { SyncCrypto.encrypt(BackupCodec.encode(repo.snapshot()).toByteArray(), code) }
        val dir = File(ctx.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, BackupCodec.fileName("fuellog-sync", "fuellog"))
        file.writeBytes(bytes)
        dialog = null
        shareFile = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    }

    fun importSync(bytes: ByteArray, code: String) = run {
        val plain = try {
            withContext(Dispatchers.Default) { SyncCrypto.decrypt(bytes, code) }
        } catch (e: WrongCodeException) {
            dialog = DataDialog.AskImportCode(bytes, wrong = true)
            return@run
        }
        val data = BackupCodec.decode(plain.decodeToString())
        safetyBackup()
        dialog = DataDialog.Message(str(R.string.settings_msg_sync_imported_title), str(R.string.settings_msg_sync_imported, data.deviceName, repo.merge(data).describe(ctx.localized().resources)))
    }

    fun setAutoFolder(uri: Uri) = run {
        ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        repo.prefs.autoBackupFolder = uri.toString()
        autoFolder = uri.toString()
        AutoBackupWorker.schedule(ctx)
        val ok = AutoBackupWorker.backupToFolder(ctx, repo) // first one right away
        lastAuto = repo.prefs.lastAutoBackup
        dialog = if (ok) DataDialog.Message(str(R.string.settings_msg_auto_on_title), str(R.string.settings_msg_auto_on, AutoBackupWorker.KEEP))
        else DataDialog.Message(str(R.string.settings_msg_auto_fail_title), str(R.string.settings_msg_auto_fail))
    }

    fun turnOffAuto() {
        repo.prefs.autoBackupFolder?.let { u ->
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        repo.prefs.autoBackupFolder = null
        autoFolder = null
        AutoBackupWorker.cancel(ctx)
    }

    /** Before any restore or import, keep a copy of the current data inside the app (newest 3). */
    private suspend fun safetyBackup() = withContext(Dispatchers.IO) {
        val dir = File(ctx.filesDir, "backups").apply { mkdirs() }
        File(dir, BackupCodec.fileName("before-restore", "json")).writeText(BackupCodec.encode(repo.snapshot()))
        dir.listFiles()?.sortedByDescending { it.name }?.drop(3)?.forEach { it.delete() }
    }

    private suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val out = try {
            ctx.contentResolver.openOutputStream(uri, "wt")
        } catch (e: FileNotFoundException) {
            ctx.contentResolver.openOutputStream(uri, "w")
        } catch (e: IllegalArgumentException) {
            ctx.contentResolver.openOutputStream(uri, "w")
        }
        (out ?: throw FileNotFoundException(str(R.string.settings_err_open_write))).use { it.write(bytes) }
    }

    /** Reads at most [MAX_FILE_BYTES]; anything bigger can't be ours and would run the phone out of memory. */
    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(str(R.string.settings_err_open))
        input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_FILE_BYTES) throw BackupFormatException("This file is too big to be a Fuel Log backup or sync file.", R.string.settings_err_too_big)
            }
            out.toByteArray()
        }
    }

    private companion object {
        const val MAX_FILE_BYTES = 20 * 1024 * 1024
    }

    private fun summary(d: BackupData): String {
        val v = d.vehicles.count { it.deletedAt == null }
        val r = d.fuelEntries.count { it.deletedAt == null }
        val e = d.expenses.count { it.deletedAt == null }
        return str(
            R.string.settings_summary,
            plural(R.plurals.settings_count_vehicles, v), plural(R.plurals.settings_count_refuels, r), plural(R.plurals.settings_count_expenses, e),
        )
    }

    fun restoreSummary(d: BackupData) = str(R.string.settings_restore_has, summary(d), d.deviceName, Fmt.date(d.exportedAt), Fmt.time(d.exportedAt))
}

@Composable
fun DataSection(onSync: () -> Unit, sectionTitle: @Composable (String) -> Unit) {
    val vm: DataViewModel = viewModel()
    val context = LocalContext.current

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::backupTo) }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openFile) }
    val refuelCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let { u -> vm.exportCsv(u, expenses = false) } }
    val expenseCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let { u -> vm.exportCsv(u, expenses = true) } }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::setAutoFolder) }

    val sendSyncTitle = stringResource(R.string.settings_send_sync_file)
    LaunchedEffect(vm.shareFile) {
        val uri = vm.shareFile ?: return@LaunchedEffect
        vm.shareFile = null
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, sendSyncTitle))
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sectionTitle(stringResource(R.string.settings_section_backup))
        Text(stringResource(R.string.settings_backup_hint), style = MaterialTheme.typography.bodySmall, color = muted)
        Button(stringResource(R.string.settings_backup_now)) { backupLauncher.launch(BackupCodec.fileName("fuellog-backup", "json")) }
        Button(stringResource(R.string.settings_restore_or_import)) { openLauncher.launch(arrayOf("*/*")) }
        Text(
            if (vm.autoFolder == null) stringResource(R.string.settings_auto_off)
            else if (vm.lastAuto > 0) stringResource(R.string.settings_auto_on_last, Fmt.date(vm.lastAuto))
            else stringResource(R.string.settings_auto_on),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (vm.autoFolder == null) Button(stringResource(R.string.settings_auto_choose_folder)) { folderLauncher.launch(null) }
        else Button(stringResource(R.string.settings_auto_turn_off)) { vm.turnOffAuto() }

        sectionTitle(stringResource(R.string.settings_section_share))
        Text(
            stringResource(R.string.settings_share_hint),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        androidx.compose.material3.Button(onClick = onSync, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.settings_sync_with_phone)) }
        Text(
            stringResource(R.string.settings_share_file_hint),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Button(stringResource(R.string.settings_send_sync_file)) { vm.askExportCode() }

        sectionTitle(stringResource(R.string.settings_section_export))
        Button(stringResource(R.string.settings_export_refuels)) { refuelCsv.launch(BackupCodec.fileName("fuellog-refuels", "csv")) }
        Button(stringResource(R.string.settings_export_expenses)) { expenseCsv.launch(BackupCodec.fileName("fuellog-expenses", "csv")) }
    }

    when (val d = vm.dialog) {
        null -> Unit
        DataDialog.Busy -> AlertDialog(
            onDismissRequest = {}, confirmButton = {},
            text = { Column { CircularProgressIndicator(); Text(stringResource(R.string.settings_working), Modifier.fillMaxWidth()) } },
        )
        is DataDialog.Message -> AlertDialog(
            onDismissRequest = vm::dismiss, title = { Text(d.title) }, text = { Text(d.text) },
            confirmButton = { TextButton(onClick = vm::dismiss) { Text(stringResource(R.string.action_ok)) } },
        )
        is DataDialog.ConfirmRestore -> AlertDialog(
            onDismissRequest = vm::dismiss,
            title = { Text(stringResource(R.string.settings_restore_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(vm.restoreSummary(d.data))
                    Text(stringResource(R.string.settings_restore_explain))
                    Text(stringResource(R.string.settings_restore_safety), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            },
            confirmButton = { TextButton(onClick = { vm.restore(d.data, replace = false) }) { Text(stringResource(R.string.settings_merge)) } },
            dismissButton = {
                Column {
                    TextButton(onClick = { vm.restore(d.data, replace = true) }) { Text(stringResource(R.string.settings_replace), color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = vm::dismiss) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
        DataDialog.AskExportCode -> CodeDialog(
            title = stringResource(R.string.settings_code_title_export),
            hint = stringResource(R.string.settings_code_hint_export),
            wrong = false, onDismiss = vm::dismiss, onConfirm = vm::createSyncFile,
        )
        is DataDialog.AskImportCode -> CodeDialog(
            title = stringResource(R.string.settings_code_title_import),
            hint = stringResource(R.string.settings_code_hint_import),
            wrong = d.wrong, onDismiss = vm::dismiss, onConfirm = { vm.importSync(d.bytes, it) },
        )
    }
}

@Composable
private fun Button(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(text) }
}

@Composable
private fun CodeDialog(title: String, hint: String, wrong: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val ok = code.trim().length >= SyncCrypto.MIN_CODE_LENGTH
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hint, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = code, onValueChange = { code = it }, singleLine = true,
                    label = { Text(stringResource(R.string.settings_code_label, SyncCrypto.MIN_CODE_LENGTH)) },
                    isError = wrong,
                    supportingText = if (wrong) ({ Text(stringResource(R.string.settings_code_wrong)) }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onConfirm(code.trim()) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
