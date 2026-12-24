package app.fuellog.domain

import androidx.annotation.StringRes
import app.fuellog.R
import app.fuellog.data.Reminder
import app.fuellog.data.VehicleDocument
import app.fuellog.data.VehicleType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class DueStatus { OK, DUE_SOON, OVERDUE }

/** Where a service reminder stands. Negative remaining values mean overdue by that much. */
data class ReminderState(
    val status: DueStatus,
    val dueOdometer: Double?,
    val kmLeft: Double?,
    val dueDate: LocalDate?,
    val daysLeft: Long?,
    /** 0..1+ share of the interval already used, by whichever limit is closer. */
    val used: Double,
)

data class DocumentState(val status: DueStatus, val daysLeft: Long)

data class ReminderTemplate(@StringRes val titleRes: Int, val intervalKm: Double?, val intervalMonths: Int?)

object Reminders {
    /** "Due soon" once less than this share of the interval is left. */
    const val DUE_SOON_SHARE = 0.1
    /** Documents count as due soon within this many days. */
    const val DOC_SOON_DAYS = 30L
    /** Days before expiry when a document notification goes out (0 = on the day). */
    val DOC_NOTIFY_DAYS = listOf(30L, 7L, 1L, 0L)

    fun state(r: Reminder, currentOdometer: Double, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): ReminderState {
        val kmInterval = r.intervalKm?.takeIf { it > 0 }
        val months = r.intervalMonths?.takeIf { it > 0 }

        val dueOdo = kmInterval?.let { r.lastDoneOdometer + it }
        val kmLeft = dueOdo?.let { it - currentOdometer }
        val kmUsed = kmInterval?.let { (currentOdometer - r.lastDoneOdometer) / it }

        val lastDate = Instant.ofEpochMilli(r.lastDoneDate).atZone(zone).toLocalDate()
        val dueDate = months?.let { lastDate.plusMonths(it.toLong()) }
        val daysLeft = dueDate?.let { ChronoUnit.DAYS.between(today, it) }
        val dayUsed = dueDate?.let {
            val total = ChronoUnit.DAYS.between(lastDate, it).coerceAtLeast(1)
            ChronoUnit.DAYS.between(lastDate, today).toDouble() / total
        }

        val used = listOfNotNull(kmUsed, dayUsed).maxOrNull() ?: 0.0
        val status = when {
            (kmLeft != null && kmLeft <= 0) || (daysLeft != null && daysLeft <= 0) -> DueStatus.OVERDUE
            used >= 1 - DUE_SOON_SHARE -> DueStatus.DUE_SOON
            else -> DueStatus.OK
        }
        return ReminderState(status, dueOdo, kmLeft, dueDate, daysLeft, used)
    }

    fun documentState(d: VehicleDocument, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): DocumentState {
        val expiry = Instant.ofEpochMilli(d.expiryDate).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, expiry)
        val status = when {
            days < 0 -> DueStatus.OVERDUE
            days <= DOC_SOON_DAYS -> DueStatus.DUE_SOON
            else -> DueStatus.OK
        }
        return DocumentState(status, days)
    }

    /** The notification milestone a document has reached today, if any (30, 7, 1 or 0 days; -1 once expired). */
    fun documentMilestone(daysLeft: Long): Long? = when {
        daysLeft < 0 -> -1
        else -> DOC_NOTIFY_DAYS.filter { daysLeft <= it }.minOrNull()
    }

    fun templates(type: VehicleType): List<ReminderTemplate> = when (type) {
        VehicleType.SCOOTER, VehicleType.BIKE -> listOf(
            ReminderTemplate(R.string.rem_tpl_engine_oil, 3_000.0, 6),
            ReminderTemplate(R.string.rem_tpl_general_service, 3_000.0, 6),
            ReminderTemplate(R.string.rem_tpl_air_filter, 12_000.0, 12),
            ReminderTemplate(R.string.rem_tpl_spark_plug, 12_000.0, null),
            ReminderTemplate(R.string.rem_tpl_brake_check, 6_000.0, 6),
        )
        VehicleType.CAR, VehicleType.OTHER -> listOf(
            ReminderTemplate(R.string.rem_tpl_engine_oil_filter, 10_000.0, 12),
            ReminderTemplate(R.string.rem_tpl_general_service, 10_000.0, 12),
            ReminderTemplate(R.string.rem_tpl_air_filter, 20_000.0, 24),
            ReminderTemplate(R.string.rem_tpl_tyre_rotation, 10_000.0, null),
            ReminderTemplate(R.string.rem_tpl_coolant, 40_000.0, 24),
            ReminderTemplate(R.string.rem_tpl_brake_fluid, null, 24),
        )
    }
}
