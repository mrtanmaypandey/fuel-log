package app.fuellog.ui.settings

import android.content.Context
import android.net.Uri
import app.fuellog.R
import app.fuellog.data.BackupCodec
import app.fuellog.data.BackupFormatException
import app.fuellog.data.Repository
import app.fuellog.ui.common.localized
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_FILE_BYTES = 20 * 1024 * 1024

/** Before any restore or import, keep a copy of the current data inside the app (newest 3). */
internal suspend fun keepSafetyCopy(ctx: Context, repo: Repository) = withContext(Dispatchers.IO) {
    val dir = File(ctx.filesDir, "backups").apply { mkdirs() }
    File(dir, BackupCodec.fileName("before-restore", "json")).writeText(BackupCodec.encode(repo.snapshot()))
    dir.listFiles()?.sortedByDescending { it.name }?.drop(3)?.forEach { it.delete() }
}

/** Reads at most [MAX_FILE_BYTES]; anything bigger can't be ours and would run the phone out of memory. */
internal suspend fun readFile(ctx: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
    val input = ctx.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(ctx.localized().getString(R.string.settings_err_open))
    input.use { stream ->
        val out = ByteArrayOutputStream()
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
