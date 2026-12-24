package app.fuellog.domain

import androidx.annotation.StringRes
import app.fuellog.R
import app.fuellog.data.FuelEntry
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class MileageMethod { FUEL_LIGHT, TANK_FULL }

/** An exact measurement between two reference refuels (fuel light on, or tank full). */
data class MileageSegment(
    val startOdometer: Double,
    val endOdometer: Double,
    val endTime: Long,
    val litres: Double,
    val method: MileageMethod,
) {
    val distance: Double get() = endOdometer - startOdometer
    val kmpl: Double get() = distance / litres
}

data class MileagePoint(val time: Long, val kmpl: Double)

data class NextRefuel(
    val rangeKm: Double,
    val atOdometer: Double,
    /** True when the estimate is for the fuel light coming on rather than an empty tank. */
    val untilLight: Boolean,
)

data class VehicleStats(
    val entryCount: Int,
    val distance: Double,
    val totalSpent: Double,
    val totalLitres: Double,
    /** Headline mileage: exact if any exact segment exists, otherwise estimated. */
    val average: Double?,
    val averageExact: Boolean,
    val exactCount: Int,
    val latest: Double?,
    val latestExact: Boolean,
    val best: Double?,
    val worst: Double?,
    val fuelCostPerKm: Double?,
    val avgKmBetween: Double?,
    val avgAmount: Double?,
    val lastEntryTime: Long?,
    val exactSegments: List<MileageSegment>,
    val estimatePoints: List<MileagePoint>,
    val nextRefuel: NextRefuel?,
)

data class MonthTotals(val month: YearMonth, val spent: Double, val litres: Double, val km: Double)

object MileageEngine {
    const val DEFAULT_WINDOW = 6
    /** Fewer refuels than this and the estimate is too noisy to show. */
    const val MIN_ENTRIES = 3

    private val order = compareBy<FuelEntry>({ it.dateTime }, { it.odometer })

    /**
     * Exact mileage between consecutive reference refuels.
     * Fuel light: the light comes on at about the same level each time, so fuel used between
     * two light-on refuels A and B is everything added from A up to (not including) B.
     * Tank full: between two full refuels A and B, fuel used is everything added after A up to and including B.
     */
    fun exactSegments(entries: List<FuelEntry>): List<MileageSegment> {
        val s = entries.sortedWith(order)
        val out = mutableListOf<MileageSegment>()

        var lightStart = -1
        var fullStart = -1
        s.forEachIndexed { i, e ->
            if (e.isFuelLightOn) {
                if (lightStart >= 0) {
                    val litres = (lightStart until i).sumOf { s[it].litres }
                    out.addIfValid(s[lightStart].odometer, e.odometer, e.dateTime, litres, MileageMethod.FUEL_LIGHT)
                }
                lightStart = i
            }
            if (e.isTankFull) {
                if (fullStart >= 0) {
                    val litres = (fullStart + 1..i).sumOf { s[it].litres }
                    out.addIfValid(s[fullStart].odometer, e.odometer, e.dateTime, litres, MileageMethod.TANK_FULL)
                }
                fullStart = i
            }
        }
        return out.sortedBy { it.endTime }
    }

    private fun MutableList<MileageSegment>.addIfValid(start: Double, end: Double, time: Long, litres: Double, m: MileageMethod) {
        if (end > start && litres > 0) add(MileageSegment(start, end, time, litres, m))
    }

    /**
     * Estimated mileage without reference refuels: over a window of refuels, the fuel added
     * by all but the last one was burned covering the distance from the first to the last.
     * Tank-level differences at the window's ends are the error, and they shrink as the window grows.
     */
    fun estimate(window: List<FuelEntry>): Double? {
        if (window.size < MIN_ENTRIES) return null
        val distance = window.last().odometer - window.first().odometer
        val litres = window.dropLast(1).sumOf { it.litres }
        return if (distance > 0 && litres > 0) distance / litres else null
    }

    fun rollingPoints(entries: List<FuelEntry>, window: Int = DEFAULT_WINDOW): List<MileagePoint> {
        val s = entries.sortedWith(order)
        return (MIN_ENTRIES - 1..s.lastIndex).mapNotNull { i ->
            val w = s.subList(maxOf(0, i - window + 1), i + 1)
            estimate(w)?.let { MileagePoint(s[i].dateTime, it) }
        }
    }

    /**
     * @param from only refuels at or after this time count; null for all time.
     * The refuel just before [from] is used as the starting odometer so the first gap is counted.
     */
    fun stats(
        entries: List<FuelEntry>,
        tankCapacity: Double?,
        reserve: Double?,
        from: Long? = null,
        window: Int = DEFAULT_WINDOW,
    ): VehicleStats {
        val all = entries.sortedWith(order)
        val firstIn = if (from == null) 0 else all.indexOfFirst { it.dateTime >= from }.let { if (it < 0) all.size else it }
        val inRange = all.subList(firstIn, all.size)
        val withContext = all.subList(maxOf(0, firstIn - 1), all.size)

        val exact = exactSegments(all).filter { from == null || it.endTime >= from }
        val points = rollingPoints(all, window).filter { from == null || it.time >= from }
        val exactAvg = exact.takeIf { it.isNotEmpty() }?.let { segs -> segs.sumOf { it.distance } / segs.sumOf { it.litres } }
        val estimated = estimate(withContext)
        val average = exactAvg ?: estimated

        val last = all.lastOrNull()
        val lastExact = exact.lastOrNull()?.takeIf { last != null && it.endTime == last.dateTime }
        val latest = lastExact?.kmpl ?: points.lastOrNull()?.kmpl

        val bestWorst = when {
            exact.size >= 2 -> exact.map { it.kmpl }
            points.size >= 2 -> points.map { it.kmpl }
            else -> emptyList()
        }

        val distance = if (withContext.size >= 2) withContext.last().odometer - withContext.first().odometer else 0.0
        // The last refuel's fuel hasn't been burned yet, so it isn't part of the cost of the distance so far.
        val burnedCost = withContext.dropLast(1).sumOf { it.amount }
        val gaps = withContext.zipWithNext { a, b -> b.odometer - a.odometer }.filter { it > 0 }

        // Next refuel always uses the all-time figure: it's about the vehicle, not the chosen range.
        val overall = exactSegments(all).takeIf { it.isNotEmpty() }?.let { s -> s.sumOf { it.distance } / s.sumOf { it.litres } }
            ?: estimate(all)

        return VehicleStats(
            entryCount = inRange.size,
            distance = distance,
            totalSpent = inRange.sumOf { it.amount },
            totalLitres = inRange.sumOf { it.litres },
            average = average,
            averageExact = exactAvg != null,
            exactCount = exact.size,
            latest = latest,
            latestExact = lastExact != null,
            best = bestWorst.maxOrNull(),
            worst = bestWorst.minOrNull(),
            fuelCostPerKm = if (distance > 0 && burnedCost > 0) burnedCost / distance else null,
            avgKmBetween = gaps.takeIf { it.isNotEmpty() }?.average(),
            avgAmount = inRange.takeIf { it.isNotEmpty() }?.map { it.amount }?.average(),
            lastEntryTime = last?.dateTime,
            exactSegments = exact,
            estimatePoints = points,
            nextRefuel = if (last != null && overall != null) nextRefuel(last, overall, tankCapacity, reserve) else null,
        )
    }

    fun nextRefuel(last: FuelEntry, kmpl: Double, tankCapacity: Double?, reserve: Double?): NextRefuel {
        val (litres, untilLight) = when {
            last.isTankFull && tankCapacity != null -> (tankCapacity - (reserve ?: 0.0)) to (reserve != null)
            else -> last.litres to last.isFuelLightOn
        }
        val range = litres * kmpl
        return NextRefuel(range, last.odometer + range, untilLight)
    }

    /** Totals per calendar month, with empty months filled in. Distance goes to the month of the later refuel. */
    fun monthly(entries: List<FuelEntry>, zone: ZoneId = ZoneId.systemDefault()): List<MonthTotals> {
        val s = entries.sortedWith(order)
        if (s.isEmpty()) return emptyList()
        fun ym(ms: Long) = YearMonth.from(Instant.ofEpochMilli(ms).atZone(zone))
        val spent = HashMap<YearMonth, Double>()
        val litres = HashMap<YearMonth, Double>()
        val km = HashMap<YearMonth, Double>()
        s.forEachIndexed { i, e ->
            val m = ym(e.dateTime)
            spent[m] = (spent[m] ?: 0.0) + e.amount
            litres[m] = (litres[m] ?: 0.0) + e.litres
            if (i > 0) km[m] = (km[m] ?: 0.0) + (e.odometer - s[i - 1].odometer).coerceAtLeast(0.0)
        }
        val out = mutableListOf<MonthTotals>()
        var m = ym(s.first().dateTime)
        val end = ym(s.last().dateTime)
        while (m <= end) {
            out += MonthTotals(m, spent[m] ?: 0.0, litres[m] ?: 0.0, km[m] ?: 0.0)
            m = m.plusMonths(1)
        }
        return out
    }
}

enum class TimeRange(val label: String, @StringRes val labelRes: Int, private val months: Long?) {
    M1("1M", R.string.dash_range_1m, 1), M3("3M", R.string.dash_range_3m, 3), M6("6M", R.string.dash_range_6m, 6),
    Y1("1Y", R.string.dash_range_1y, 12), ALL("All", R.string.dash_range_all, null);

    /** Start of the range in epoch millis, or null for all time. */
    fun from(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long? =
        months?.let { Instant.ofEpochMilli(now).atZone(zone).minusMonths(it).toInstant().toEpochMilli() }
}
