package app.fuellog.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToLong

data class FuelioRefuel(
    val fuel: FuelType,
    val dateTime: Long,
    val odometer: Double,
    val litres: Double,
    val amount: Double,
    val isTankFull: Boolean,
    val missedBefore: Boolean,
    val station: String?,
    val note: String?,
) {
    val pricePerUnit: Double get() = amount / litres
}

data class FuelioCost(
    val date: Long,
    val odometer: Double?,
    val amount: Double,
    val title: String?,
    /** The category's name in Fuelio, "" when it had none. */
    val category: String,
    val note: String?,
)

/** One vehicle, as read from a Fuelio CSV file. Everything is already in km and litres. */
data class FuelioFile(
    val vehicleName: String,
    /** The main fuel: petrol for a car that also takes CNG. */
    val fuelType: FuelType,
    /** False when the file names none, or one this app has no type for (LPG, ethanol, electricity and so on). */
    val fuelTypeKnown: Boolean,
    val tankCapacityL: Double?,
    val secondFuel: FuelType?,
    val cngCapacityKg: Double?,
    /** Oldest first. */
    val refuels: List<FuelioRefuel>,
    val costs: List<FuelioCost>,
    /** Refuels left out because the file has neither an amount nor a price for them. */
    val withoutPrice: Int,
    /** Rows left out because the date, odometer or litres can't be read. */
    val unreadable: Int,
    /** Refuels of a second fuel that can't be kept (LPG beside petrol, say), left out. */
    val secondTank: Int,
    /** Refuels Fuelio itself has marked as "missed". */
    val markedMissed: Int,
) {
    val refuelsFound: Int get() = refuels.size + withoutPrice + unreadable + secondTank

    /** Category names, with how many costs each has, that match nothing in Fuel Log. */
    val unknownCategories: Map<String, Int>
        get() = costs.filter { it.category.isNotEmpty() && Fuelio.category(it.category) == null }.groupingBy { it.category }.eachCount()
}

class NotFuelioException : Exception("Not a Fuelio file")

/**
 * Reads the CSV file Fuelio exports: sections that start with "## Vehicle", "## Log", "## CostCategories" and
 * "## Costs", each followed by a row of column names. Columns are found by name, since versions add more of them.
 */
object Fuelio {
    private const val KM_PER_MILE = 1.609344
    private const val L_PER_US_GALLON = 3.785411784
    private const val L_PER_UK_GALLON = 4.54609

    fun read(text: String, zone: ZoneId = ZoneId.systemDefault()): FuelioFile {
        val sections = sections(rows(text.removePrefix("\uFEFF")))
        val vehicle = sections["vehicle"]?.firstOrNull() ?: throw NotFuelioException()
        val log = sections["log"] ?: throw NotFuelioException()

        val pattern = vehicle["importcsvdateformat"]
        val km = if (vehicle["distunit"] == "1") KM_PER_MILE else 1.0
        val litre = when (vehicle["fuelunit"]) { "1" -> L_PER_US_GALLON; "2" -> L_PER_UK_GALLON; else -> 1.0 }

        // Each fuel is read on its own: a row of one says nothing about the other, so it leaves no gap in it either.
        val (main, second) = log.partition { (it["tanknumber"]?.toIntOrNull() ?: 1) < 2 }

        val names = sections["costcategories"].orEmpty().associate { (it["costtypeid"] ?: "") to (it["name"] ?: "") }
        val costs = sections["costs"].orEmpty().mapNotNull { r ->
            // Templates only hold a reminder, and Fuel Log has no income.
            if (r["istemplate"] == "1" || r["isincome"] == "1") return@mapNotNull null
            val amount = number(r["cost"])?.takeIf { it > 0 } ?: return@mapNotNull null
            val date = date(r["date"], pattern, zone) ?: return@mapNotNull null
            FuelioCost(
                date, number(r["odo"])?.takeIf { it > 0 }?.times(km), amount,
                r["costtitle"].clean(), names[r["costtypeid"]].clean() ?: "", r["notes"].clean(),
            )
        }

        // Some files leave the vehicle's own type at 0 and only name the fuel on each refuel.
        fun type(s: String?) = s?.toIntOrNull()?.takeIf { it >= 100 }
        val type = type(vehicle["tank1type"])
            ?: main.mapNotNull { type(it["fueltype"]) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
        val fuel = fuelOf(type)
        val fuel2 = (type(vehicle["tank2type"]) ?: second.firstNotNullOfOrNull { type(it["fueltype"]) })?.takeIf { it in 100..299 || it in 500..599 }?.let(::fuelOf)
        val dual = second.isNotEmpty() && setOf(fuel, fuel2) == setOf(FuelType.PETROL, FuelType.CNG)

        // CNG is sold and logged in kg, so there is no volume to convert.
        fun factor(f: FuelType) = if (f == FuelType.CNG) 1.0 else litre
        fun capacity(tank: Int, f: FuelType) = number(vehicle["tank${tank}capacity"])?.takeIf { it > 0 }?.times(factor(f))
        val read = readLog(main, fuel, km, factor(fuel), pattern, zone)
        val read2 = if (dual) readLog(second, fuel2!!, km, factor(fuel2), pattern, zone) else LogResult(emptyList(), 0, 0, 0)
        val petrolTank = if (dual && fuel == FuelType.CNG) 2 else 1
        val mainFuel = if (dual) FuelType.PETROL else fuel
        return FuelioFile(
            vehicleName = vehicle["name"].clean() ?: "Fuelio",
            fuelType = mainFuel,
            fuelTypeKnown = type in 100..299 || type in 500..599,
            tankCapacityL = capacity(petrolTank, mainFuel),
            secondFuel = if (dual) FuelType.CNG else null,
            cngCapacityKg = if (dual) capacity(3 - petrolTank, FuelType.CNG) else null,
            refuels = (read.refuels + read2.refuels).sortedWith(compareBy({ it.dateTime }, { it.odometer })), costs = costs.sortedBy { it.date },
            withoutPrice = read.withoutPrice + read2.withoutPrice, unreadable = read.unreadable + read2.unreadable,
            secondTank = if (dual) 0 else second.size, markedMissed = read.markedMissed + read2.markedMissed,
        )
    }

    private fun fuelOf(type: Int) = when (type) { in 200..299 -> FuelType.DIESEL; in 500..599 -> FuelType.CNG; else -> FuelType.PETROL }

    private class LogResult(val refuels: List<FuelioRefuel>, val withoutPrice: Int, val unreadable: Int, val markedMissed: Int)

    private class LogRow(val dateTime: Long?, val odometer: Double?, val refuel: FuelioRefuel?)

    private fun readLog(rows: List<Map<String, String>>, fuelType: FuelType, km: Double, litre: Double, pattern: String?, zone: ZoneId): LogResult {
        var noPrice = 0
        var unreadable = 0
        val parsed = rows.map { r ->
            val date = date(r["data"] ?: r["date"], pattern, zone)
            val odo = number(r["odo"])?.takeIf { it >= 0 }
            var fuel = number(r["fuel"])?.takeIf { it > 0 }
            var amount = number(r["price"])?.takeIf { it > 0 }
            val unitPrice = number(r["volumeprice"])?.takeIf { it > 0 }
            if (fuel == null && amount != null && unitPrice != null) fuel = amount / unitPrice
            if (amount == null && fuel != null && unitPrice != null) amount = fuel * unitPrice
            val refuel = when {
                date == null || odo == null || fuel == null -> { unreadable++; null }
                amount == null -> { noPrice++; null }
                else -> FuelioRefuel(
                    fuelType, date, odo * km, fuel * litre, amount, r["full"] == "1",
                    missedBefore = r["missed"] == "1" || (number(r["excludedistance"]) ?: 0.0) > 0,
                    station = r["city"].clean(), note = r["notes"].clean(),
                )
            }
            LogRow(date, odo?.times(km), refuel)
        }

        // Oldest first. A row without a readable date or odometer takes its neighbour's and stays right after it.
        val dates = parsed.mapNotNull { it.dateTime }
        val oldestFirst = if (dates.isNotEmpty() && dates.first() > dates.last()) parsed.reversed() else parsed
        var lastDate = Long.MIN_VALUE
        var lastOdo = 0.0
        val ordered = oldestFirst.map { row ->
            lastDate = row.dateTime ?: lastDate
            lastOdo = row.odometer ?: lastOdo
            Triple(lastDate, lastOdo, row)
        }.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }

        // Fuel from a row that is left out was still burned, so the next refuel has a gap before it.
        var gap = false
        val refuels = mutableListOf<FuelioRefuel>()
        ordered.forEach { row ->
            val r = row.refuel
            if (r == null) gap = true
            else { refuels += if (gap) r.copy(missedBefore = true) else r; gap = false }
        }
        return LogResult(refuels, noPrice, unreadable, parsed.count { it.refuel?.missedBefore == true })
    }

    /** The Fuel Log category a Fuelio one means, or null when nothing fits. */
    fun category(name: String): ExpenseCategory? {
        val n = name.lowercase(Locale.ROOT)
        fun has(vararg words: String) = words.any { it in n }
        return when {
            has("parking", "toll") -> ExpenseCategory.PARKING_TOLL
            has("insurance") -> ExpenseCategory.INSURANCE
            has("puc", "pollution", "emission") -> ExpenseCategory.PUC
            has("tyre", "tire") -> ExpenseCategory.TYRES
            has("wash", "cleaning") -> ExpenseCategory.WASH
            has("repair") -> ExpenseCategory.REPAIR
            has("service", "maintenance") -> ExpenseCategory.SERVICE
            n.split(' ', '/').any { it == "part" || it == "parts" } -> ExpenseCategory.PARTS
            n == "other" || n == "others" || n.startsWith("misc") -> ExpenseCategory.OTHER
            else -> null
        }
    }

    /** What Fuel Log should remember in the note: the title, the old category if it was renamed, and the old note. */
    fun note(c: FuelioCost, saved: ExpenseCategory): String? = listOfNotNull(
        c.title?.takeIf { !it.equals("No title", ignoreCase = true) },
        c.category.takeIf { it.isNotEmpty() && !it.equals(saved.label, ignoreCase = true) && !it.equals(c.title, ignoreCase = true) },
        c.note,
    ).distinct().joinToString(" · ").ifEmpty { null }

    /** The file's refuels that [into] can hold; null is a new vehicle, which holds them all. A petrol car takes CNG too from now on. */
    fun fitting(file: FuelioFile, into: Vehicle?): List<FuelioRefuel> =
        if (into == null || into.isDual || file.secondFuel == null || into.fuelType == FuelType.PETROL) file.refuels
        else file.refuels.filter { it.fuel == if (into.fuelType == FuelType.CNG) FuelType.CNG else FuelType.PETROL }

    /** Refuels not in [existing] yet: same day, odometer reading and, with two fuels, fuel means it's the same one. */
    fun newRefuels(file: FuelioFile, existing: List<FuelEntry>, into: Vehicle? = null, zone: ZoneId = ZoneId.systemDefault()): List<FuelioRefuel> {
        val twoFuels = into?.isDual == true || file.secondFuel != null && into?.fuelType == FuelType.PETROL
        return notYetIn(existing.map { Triple(day(it.dateTime, zone), it.odometer.roundToLong(), if (twoFuels) it.fuelFor(into!!) else null) }, fitting(file, into)) {
            Triple(day(it.dateTime, zone), it.odometer.roundToLong(), if (twoFuels) it.fuel else null)
        }
    }

    /** Costs not in [existing] yet: same day and same amount means it's the same one. */
    fun newCosts(file: FuelioFile, existing: List<Expense>, zone: ZoneId = ZoneId.systemDefault()): List<FuelioCost> =
        notYetIn(existing.map { day(it.date, zone) to (it.amount * 100).roundToLong() }, file.costs) {
            day(it.date, zone) to (it.amount * 100).roundToLong()
        }

    /** Counts, not just contains: two equal tolls on one day are two costs. */
    private fun <T, K> notYetIn(have: List<K>, incoming: List<T>, key: (T) -> K): List<T> {
        val left = have.groupingBy { it }.eachCount().toMutableMap()
        return incoming.filter { item ->
            val k = key(item)
            val n = left[k] ?: 0
            if (n > 0) left[k] = n - 1
            n == 0
        }
    }

    private fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    /** Plain numbers use a dot, but accept a decimal comma too. */
    private fun number(s: String?): Double? {
        val t = s?.trim() ?: return null
        return (if ('.' in t) t.replace(",", "") else t.replace(',', '.')).toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** "2026-12-14", "2026-12-14 18:30" or the date format named in the file. No time of day means noon. */
    private fun date(s: String?, pattern: String?, zone: ZoneId): Long? {
        val parts = s?.trim()?.split(' ', 'T', limit = 2) ?: return null
        val formats = listOfNotNull("yyyy-MM-dd", pattern?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }, "dd.MM.yyyy")
        val day = formats.firstNotNullOfOrNull { f ->
            runCatching { LocalDate.parse(parts[0], DateTimeFormatter.ofPattern(f, Locale.ROOT)) }.getOrNull()
        }?.takeIf { it.year in 1950..2200 } ?: return null
        val time = parts.getOrNull(1)?.trim()?.take(5)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.NOON
        return day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** Section name to its rows, each row a map from column name ("Odo (km)" becomes "odo") to value. */
    private fun sections(rows: List<List<String>>): Map<String, List<Map<String, String>>> {
        val out = HashMap<String, MutableList<Map<String, String>>>()
        var current: MutableList<Map<String, String>>? = null
        var columns: List<String>? = null
        rows.forEach { row ->
            val first = row.first().trim()
            when {
                first.startsWith("##") -> {
                    current = out.getOrPut(first.trimStart('#').trim().lowercase(Locale.ROOT)) { mutableListOf() }
                    columns = null
                }
                current == null || row.all { it.isBlank() } -> Unit
                columns == null -> columns = row.map { it.substringBefore('(').trim().lowercase(Locale.ROOT) }
                else -> current!! += columns!!.zip(row).toMap()
            }
        }
        return out
    }

    /** Splits CSV text into rows. Quoted cells can hold commas, line breaks and doubled quotes. */
    internal fun rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row += cell.toString(); cell.clear() }
        fun endRow() { endCell(); if (row.size > 1 || row[0].isNotBlank()) rows += row; row = mutableListOf() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> endCell()
                c == '\n' -> endRow()
                c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        endRow()
        return rows
    }
}
