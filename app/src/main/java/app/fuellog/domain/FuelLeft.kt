package app.fuellog.domain

import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.OdometerReading
import app.fuellog.data.Vehicle
import kotlin.math.max

/** An odometer value seen at a time: from a refuel, an expense with a reading, or an odometer update. */
data class OdoPoint(val odometer: Double, val at: Long)

/**
 * Fuel in the tank now.
 * [litres] is at least this much when [known] is false (no refuel ever fixed the level: no "tank full" with a
 * tank size, no "fuel light on"). [projectedKm] is distance assumed driven since the last reading, from [kmPerDay].
 */
data class FuelLeftEstimate(
    val litres: Double,
    val known: Boolean,
    val tankLitres: Double?,
    val rangeKm: Double?,
    val kmpl: Double?,
    val lastReading: OdoPoint,
    val drivenKm: Double,
    val projectedKm: Double,
    val kmPerDay: Double?,
) {
    val fraction: Double? get() = tankLitres?.takeIf { it > 0 }?.let { (litres / it).coerceIn(0.0, 1.0) }
    val estimatedOdometer: Double get() = lastReading.odometer + projectedKm
}

object FuelLeft {
    private const val DAY = 86_400_000.0

    /** Every odometer value known for the vehicle, oldest first. */
    fun points(entries: List<FuelEntry>, expenses: List<Expense>, readings: List<OdometerReading>): List<OdoPoint> =
        (entries.filter { it.deletedAt == null }.map { OdoPoint(it.odometer, it.dateTime) } +
            expenses.filter { it.deletedAt == null }.mapNotNull { e -> e.odometer?.let { OdoPoint(it, e.date) } } +
            readings.filter { it.deletedAt == null }.map { OdoPoint(it.odometer, it.date) })
            .sortedWith(compareBy({ it.at }, { it.odometer }))

    /**
     * Usual km per day: from the readings in the last [windowDays] (or all of them if that's too few),
     * spanning at least 3 days. Null until there's enough history.
     */
    fun kmPerDay(points: List<OdoPoint>, now: Long, windowDays: Int = 90): Double? {
        fun rate(ps: List<OdoPoint>): Double? {
            if (ps.size < 2) return null
            val first = ps.first(); val last = ps.last()
            val days = (last.at - first.at) / DAY
            val km = last.odometer - first.odometer
            return if (days >= 3 && km >= 0) km / days else null
        }
        val recent = points.filter { it.at >= now - windowDays * DAY.toLong() }
        return rate(recent) ?: rate(points)
    }

    fun estimate(
        v: Vehicle,
        entries: List<FuelEntry>,
        expenses: List<Expense>,
        readings: List<OdometerReading>,
        kmpl: Double?,
        now: Long,
    ): FuelLeftEstimate? {
        val live = entries.filter { it.deletedAt == null }
        val last = live.maxWithOrNull(compareBy({ it.dateTime }, { it.odometer })) ?: return null
        val (afterFill, known) = CarSummary.tankAfterLastFill(live, kmpl, v.tankCapacityL, v.reserveL) ?: return null

        val pts = points(live, expenses, readings)
        // The latest reading at or after the last refuel (the refuel itself if nothing newer).
        val latest = pts.filter { it.at >= last.dateTime && it.odometer >= last.odometer }
            .maxWithOrNull(compareBy({ it.at }, { it.odometer })) ?: OdoPoint(last.odometer, last.dateTime)
        val driven = latest.odometer - last.odometer

        val perDay = kmPerDay(pts, now)
        val days = max(0.0, (now - latest.at) / DAY)
        var projected = if (perDay != null && kmpl != null) perDay * days else 0.0

        var litres = afterFill
        if (kmpl != null) {
            litres -= driven / kmpl
            // Don't project past an empty tank: the owner would have refuelled.
            projected = projected.coerceAtMost(max(0.0, litres) * kmpl)
            litres -= projected / kmpl
        }
        litres = litres.coerceAtLeast(0.0)
        return FuelLeftEstimate(
            litres = litres, known = known, tankLitres = v.tankCapacityL,
            rangeKm = kmpl?.let { litres * it }, kmpl = kmpl,
            lastReading = latest, drivenKm = driven, projectedKm = projected, kmPerDay = perDay,
        )
    }
}
