package app.fuellog.domain

import app.fuellog.data.Part
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * How worn a part is. [used] is the larger of km used / life km and months used / life months
 * (1.0 = end of its usual life), or null when the part has no life set.
 */
data class PartState(
    val ageDays: Long,
    val ageKm: Double?,
    val used: Double?,
    val kmLeft: Double?,
    val monthsLeft: Double?,
    val status: DueStatus,
    /** Days until the warranty ends (negative once it has), or null without a warranty date. */
    val warrantyDaysLeft: Long?,
)

object Parts {
    private const val DAYS_PER_MONTH = 30.4375

    fun state(p: Part, currentOdometer: Double, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): PartState {
        val fitted = Instant.ofEpochMilli(p.fittedDate).atZone(zone).toLocalDate()
        val ageDays = ChronoUnit.DAYS.between(fitted, today).coerceAtLeast(0)
        val ageMonths = ageDays / DAYS_PER_MONTH
        val ageKm = p.fittedOdometer?.let { (currentOdometer - it).coerceAtLeast(0.0) }

        val kmShare = if (p.lifeKm != null && p.lifeKm > 0 && ageKm != null) ageKm / p.lifeKm else null
        val monthShare = if (p.lifeMonths != null && p.lifeMonths > 0) ageMonths / p.lifeMonths else null
        val used = listOfNotNull(kmShare, monthShare).maxOrNull()
        val status = when {
            used == null -> DueStatus.OK
            used >= 1.0 -> DueStatus.OVERDUE
            used >= 1.0 - Reminders.DUE_SOON_SHARE -> DueStatus.DUE_SOON
            else -> DueStatus.OK
        }
        val warrantyDays = p.warrantyUntil?.let {
            ChronoUnit.DAYS.between(today, Instant.ofEpochMilli(it).atZone(zone).toLocalDate())
        }
        return PartState(
            ageDays = ageDays,
            ageKm = ageKm,
            used = used,
            kmLeft = if (p.lifeKm != null && ageKm != null) p.lifeKm - ageKm else null,
            monthsLeft = p.lifeMonths?.let { it - ageMonths },
            status = status,
            warrantyDaysLeft = warrantyDays,
        )
    }

    /** Parts still fitted (not replaced, not deleted). */
    fun current(parts: List<Part>, vehicleId: String): List<Part> =
        parts.filter { it.vehicleId == vehicleId && it.replacedAt == null && it.deletedAt == null }
}
