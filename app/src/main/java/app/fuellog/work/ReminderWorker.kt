package app.fuellog.work

import app.fuellog.ui.reminders.warrantyText
import app.fuellog.ui.reminders.partLifeText
import app.fuellog.ui.reminders.partName
import app.fuellog.domain.Parts
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.fuellog.FuelLogApp
import app.fuellog.MainActivity
import app.fuellog.R
import app.fuellog.data.DocumentType
import app.fuellog.data.displayName
import app.fuellog.domain.DueStatus
import app.fuellog.domain.Reminders
import app.fuellog.ui.common.Fmt
import app.fuellog.ui.common.localized
import app.fuellog.ui.reminders.reminderDueText
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Checks service reminders and document expiry once a day (and right after relevant changes),
 * and posts one notification per milestone. Works fully offline; no Google Play services needed.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val L = ctx.localized()
        if (!canNotify(ctx)) return Result.success() // nothing recorded, so it notifies once permission is given
        val repo = (ctx as FuelLogApp).repo
        val sent = ctx.getSharedPreferences("notified", Context.MODE_PRIVATE)
        val today = LocalDate.now()
        val vehicles = repo.allVehiclesNow().filter { !it.archived }.associateBy { it.id }
        ensureChannel(ctx, L.getString(R.string.rem_notif_channel_name))

        repo.allRemindersNow().forEach { r ->
            val v = vehicles[r.vehicleId] ?: return@forEach
            val st = Reminders.state(r, repo.currentOdometer(v), today)
            if (st.status == DueStatus.OK) return@forEach
            val key = "r:${r.id}:${r.lastDoneDate}:${r.lastDoneOdometer}:${st.status}"
            if (sent.contains(key)) return@forEach
            val statusText = L.getString(if (st.status == DueStatus.OVERDUE) R.string.rem_status_overdue else R.string.rem_status_due_soon)
            val text = L.getString(R.string.rem_notif_status_detail, statusText, reminderDueText(L, st))
            post(ctx, key, L.getString(R.string.rem_notif_title, v.name, r.title), text)
            sent.edit().putBoolean(key, true).apply()
        }

        repo.allDocumentsNow().forEach { d ->
            val v = vehicles[d.vehicleId] ?: return@forEach
            val days = Reminders.documentState(d, today).daysLeft
            val milestone = Reminders.documentMilestone(days) ?: return@forEach
            val key = "d:${d.id}:${d.expiryDate}:$milestone"
            if (sent.contains(key)) return@forEach
            val text = when {
                days < 0 -> L.resources.getQuantityString(R.plurals.rem_notif_doc_expired, abs(days).toInt(), abs(days).toInt(), Fmt.date(d.expiryDate))
                days == 0L -> L.getString(R.string.rem_notif_doc_today)
                days == 1L -> L.getString(R.string.rem_notif_doc_tomorrow)
                else -> L.resources.getQuantityString(R.plurals.rem_notif_doc_in, days.toInt(), days.toInt(), Fmt.date(d.expiryDate))
            }
            val name = if (d.type == DocumentType.OTHER && d.customName.isNullOrBlank()) L.getString(R.string.rem_document_default_name)
            else if (d.type == DocumentType.OTHER) d.displayName else L.getString(d.type.labelRes)
            post(ctx, key, L.getString(R.string.rem_notif_title, v.name, name), text)
            sent.edit().putBoolean(key, true).apply()
        }

        // Parts: once when a part reaches the end of its usual life, and at 30 / 7 / 0 days before its warranty ends.
        repo.allPartsNow().filter { it.replacedAt == null }.forEach { p ->
            val v = vehicles[p.vehicleId] ?: return@forEach
            val st = Parts.state(p, repo.currentOdometer(v), today)
            val name = partName(L, p)
            if (st.status != DueStatus.OK) {
                val key = "p:${p.id}:${p.fittedDate}:${st.status}"
                if (!sent.contains(key)) {
                    val text = partLifeText(L, st) ?: L.getString(R.string.part_past_life)
                    post(ctx, key, L.getString(R.string.rem_notif_title, v.name, name), text)
                    sent.edit().putBoolean(key, true).apply()
                }
            }
            val w = st.warrantyDaysLeft
            val milestone = when { w == null || w < 0 -> null; w == 0L -> 0L; w <= 7 -> 7L; w <= 30 -> 30L; else -> null }
            if (milestone != null) {
                val key = "w:${p.id}:${p.warrantyUntil}:$milestone"
                if (!sent.contains(key)) {
                    post(ctx, key, L.getString(R.string.rem_notif_title, v.name, name), warrantyText(L, p, st)!!)
                    sent.edit().putBoolean(key, true).apply()
                }
            }
        }
        return Result.success()
    }

    private fun post(ctx: Context, key: String, title: String, text: String) {
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(key.hashCode(), n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and now; try again next run.
        }
    }

    companion object {
        private const val CHANNEL = "reminders"
        private const val DAILY = "reminders-daily"
        private const val NOW = "reminders-now"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                DAILY, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build(),
            )
        }

        fun checkNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>().build(),
            )
        }

        private fun canNotify(ctx: Context): Boolean =
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun ensureChannel(ctx: Context, name: String) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
        }
    }
}
