package app.fuellog.work

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.fuellog.FuelLogApp
import app.fuellog.data.BackupCodec
import app.fuellog.data.Repository
import java.util.concurrent.TimeUnit

/** Writes a backup into the folder the user picked, once a week, keeping the newest [KEEP]. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as FuelLogApp).repo
        return if (backupToFolder(applicationContext, repo)) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "auto-backup-weekly"
        const val KEEP = 5
        const val PREFIX = "fuellog-backup-auto"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<AutoBackupWorker>(7, TimeUnit.DAYS).build(),
            )
        }

        fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(NAME) }

        /** Returns false when there's no usable folder (permission lost, folder deleted). */
        suspend fun backupToFolder(context: Context, repo: Repository): Boolean {
            val folderUri = repo.prefs.autoBackupFolder ?: return true
            val folder = DocumentFile.fromTreeUri(context, Uri.parse(folderUri)) ?: return false
            if (!folder.canWrite()) return false
            val file = folder.createFile("application/json", BackupCodec.fileName(PREFIX, "json").removeSuffix(".json")) ?: return false
            context.contentResolver.openOutputStream(file.uri)?.use { it.write(BackupCodec.encode(repo.snapshot()).toByteArray()) } ?: return false
            repo.prefs.lastAutoBackup = System.currentTimeMillis()
            folder.listFiles()
                .filter { it.name?.startsWith(PREFIX) == true }
                .sortedByDescending { it.name }
                .drop(KEEP)
                .forEach { it.delete() }
            return true
        }
    }
}
