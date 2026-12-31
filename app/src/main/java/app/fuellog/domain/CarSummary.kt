package app.fuellog.domain

import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.OdometerReading
import app.fuellog.data.Reminder
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleDocument
import app.fuellog.data.VehicleType
import app.fuellog.data.displayName
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * What the car's home screen shows. Petrol and distances are as they stood at [odometer], read at [asOf];
 * the home screen subtracts whatever has been driven since. For a petrol + CNG car the fuel is CNG, in kg.
 */
data class CarSummary(
    val vehicleName: String,
    val asOf: Long?,
    val odometer: Double,
    val litresLeft: Double?,
    /** False while [litresLeft] is only a minimum, because no refuel was ever marked "tank full" or "fuel light on". */
    val litresKnown: Boolean,
    val tankLitres: Double?,
    val kmpl: Double?,
    val rangeKm: Double?,
    val lastFill: Long?,
    val monthFuel: Double,
    val monthTotal: Double,
    val service: Service?,
    val document: Document?,
    /** "L", or "kg" when the fuel figures are about CNG. */
    val fuelUnit: String = "L",
) {
    data class Service(val title: String, val kmLeft: Double?, val dueDate: Long?, val status: DueStatus)
    data class Document(val title: String, val expiry: Long, val daysLeft: Long, val status: DueStatus)

    companion object {
        /** The car to show: the one selected in the app if it is a car, else the first car, else the selected or first vehicle. */
        fun pick(vehicles: List<Vehicle>, selectedId: String?): Vehicle? {
            val active = vehicles.filter { !it.archived && it.deletedAt == null }.sortedBy { it.createdAt }
            val cars = active.filter { it.type == VehicleType.CAR }.ifEmpty { active }
            return cars.firstOrNull { it.id == selectedId } ?: cars.firstOrNull()
        }

        /** Litres in the tank right after the last refuel, and whether a reference refuel ever fixed the level. */
        fun tankAfterLastFill(entries: List<FuelEntry>, kmpl: Double?, capacity: Double?, reserve: Double?): Pair<Double, Boolean>? {
            val s = entries.sortedWith(compareBy({ it.dateTime }, { it.odometer }))
            var level = 0.0
            var known = false
            s.forEachIndexed { i, e ->
                if (e.missedBefore) { level = 0.0; known = false }
                val burned = if (i > 0 && kmpl != null) (e.odometer - s[i - 1].odometer).coerceAtLeast(0.0) / kmpl else level
                level = (level - burned).coerceAtLeast(0.0) + e.litres
                if (e.isFuelLightOn) { level = (reserve ?: 0.0) + e.litres; known = true }
                if (e.isTankFull && capacity != null) { level = capacity; known = true }
                if (capacity != null) level = level.coerceAtMost(capacity)
            }
            return if (s.isEmpty()) null else level to known
        }

        fun build(
            v: Vehicle, entries: List<FuelEntry>, expenses: List<Expense>, reminders: List<Reminder>,
            documents: List<VehicleDocument>, now: Long, zone: ZoneId = ZoneId.systemDefault(),
            readings: List<OdometerReading> = emptyList(),
        ): CarSummary {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val stats = MileageEngine.stats(v, entries)
            val onCng = stats.dual != null
            val fills = if (onCng) entries.filter { it.fuelFor(v) == FuelType.CNG } else entries
            // Without a cylinder size, the biggest fill so far is close to it.
            val capacity = if (onCng) v.cngCapacityKg ?: fills.maxOf { it.litres } else v.tankCapacityL
            val kmpl = stats.average
            val last = fills.maxWithOrNull(compareBy({ it.dateTime }, { it.odometer }))

            val readings = entries.map { it.odometer to it.dateTime } +
                expenses.mapNotNull { x -> x.odometer?.let { it to x.date } } +
                readings.filter { it.deletedAt == null }.map { it.odometer to it.date }
            val reading = readings.maxWithOrNull(compareBy({ it.first }, { it.second }))?.takeIf { it.first >= v.startOdometer }
            val odometer = reading?.first ?: v.startOdometer

            val tank = tankAfterLastFill(fills, kmpl, capacity, if (onCng) null else v.reserveL)
            val litres = tank?.let { (l, _) ->
                val since = (odometer - last!!.odometer).coerceAtLeast(0.0)
                if (since == 0.0) l else kmpl?.let { (l - since / it).coerceAtLeast(0.0) }
            }

            val month = YearMonth.from(today)
            fun thisMonth(ms: Long) = YearMonth.from(Instant.ofEpochMilli(ms).atZone(zone)) == month
            val fuel = entries.filter { thisMonth(it.dateTime) }.sumOf { it.amount }

            val service = reminders.map { it to Reminders.state(it, odometer, today, zone) }.maxByOrNull { it.second.used }
            val doc = documents.minByOrNull { it.expiryDate }

            return CarSummary(
                vehicleName = v.name,
                asOf = reading?.second,
                odometer = odometer,
                litresLeft = litres,
                litresKnown = tank?.second ?: false,
                tankLitres = capacity,
                kmpl = kmpl,
                rangeKm = if (litres != null && kmpl != null) litres * kmpl else null,
                lastFill = entries.maxOfOrNull { it.dateTime },
                monthFuel = fuel,
                // Money received is not spending; it lowers running cost elsewhere, not this total.
                monthTotal = fuel + expenses.filter { thisMonth(it.date) && !it.category.isIncome }.sumOf { it.amount },
                fuelUnit = stats.fuel.unit,
                service = service?.let { (r, s) ->
                    Service(r.title, s.kmLeft, s.dueDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(), s.status)
                },
                document = doc?.let {
                    val s = Reminders.documentState(it, today, zone)
                    Document(it.displayName, it.expiryDate, s.daysLeft, s.status)
                },
            )
        }
    }
}
