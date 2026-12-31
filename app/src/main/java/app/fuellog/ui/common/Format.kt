package app.fuellog.ui.common

import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Vehicle
import app.fuellog.domain.Units
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    // Date formatters are made per call so they follow the in-app language after it changes.
    private val symbols = DecimalFormatSymbols(Locale.US)
    private val moneyFmt = DecimalFormat("#,##0.##", symbols)
    private val kmFmt = DecimalFormat("#,##0.#", symbols)
    private val litreFmt = DecimalFormat("0.00", symbols)
    private val dateFmt get() = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    private val shortDateFmt get() = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())
    private val timeFmt get() = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val monthFmt get() = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
    private val axisFmt get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val monthShortFmt get() = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
    private val monthYearShortFmt get() = DateTimeFormatter.ofPattern("MMM yy", Locale.getDefault())
    private val oneDecimal = DecimalFormat("0.0", symbols)

    fun money(symbol: String, v: Double) = symbol + moneyFmt.format(v)
    /** A price per litre (or per kg for CNG), shown per the user's volume unit. */
    fun price(symbol: String, v: Double, fuel: FuelType = FuelType.PETROL) =
        if (fuel == FuelType.CNG) symbol + litreFmt.format(v) + "/kg" else priceShown(symbol, Units.pricePerUnit(v))
    /** A price already per shown volume (chart data). */
    fun priceShown(symbol: String, v: Double, fuel: FuelType = FuelType.PETROL) =
        symbol + litreFmt.format(v) + "/" + if (fuel == FuelType.CNG) "kg" else Units.volLabel
    // Distances arrive in km and are shown in the user's unit (see Units).
    // In miles, whole numbers: km readings converted would otherwise all grow a stray decimal.
    fun km(v: Double) = (if (Units.miles) DecimalFormat("#,##0", symbols) else kmFmt).format(Units.dist(v)) + " " + Units.distLabel
    /** Whole km, for estimates and averages where a decimal is false precision. */
    fun kmWhole(v: Double) = DecimalFormat("#,##0", symbols).format(Units.dist(v)) + " " + Units.distLabel
    /** A value already in the shown unit (chart data). */
    fun distShown(v: Double) = kmFmt.format(v) + " " + Units.distLabel
    fun moneyWhole(symbol: String, v: Double) = symbol + DecimalFormat("#,##0", symbols).format(v)
    fun kmPlain(v: Double): String = kmFmt.format(Units.dist(v))
    /** Litres in the user's volume unit. CNG is sold by weight and always stays in kg. */
    fun litres(v: Double) = litreFmt.format(Units.vol(v)) + " " + Units.volLabel
    fun quantity(v: Double, fuel: FuelType) = if (fuel == FuelType.CNG) litreFmt.format(v) + " kg" else litres(v)
    /** "14.20 kg + 5.00 L" for a vehicle that takes two fuels: the units can't be added together. */
    fun quantity(entries: List<FuelEntry>, v: Vehicle): String =
        entries.groupBy { it.fuelFor(v) }.toSortedMap(compareByDescending { it }).map { (f, l) -> quantity(l.sumOf { it.litres }, f) }.joinToString(" + ")

    private fun zoned(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    fun date(ms: Long): String = dateFmt.format(zoned(ms))
    fun shortDate(ms: Long): String = shortDateFmt.format(zoned(ms))
    fun time(ms: Long): String = timeFmt.format(zoned(ms))
    fun month(ms: Long): String = monthFmt.format(zoned(ms))
    fun month(m: java.time.YearMonth): String = monthFmt.format(m)
    fun axisDate(ms: Long): String = axisFmt.format(zoned(ms))
    /** "Dec", or "Jan 27" for January so a year change is visible on an axis. */
    fun monthAxis(m: java.time.YearMonth): String =
        if (m.monthValue == 1) monthYearShortFmt.format(m) else monthShortFmt.format(m)

    /** Mileage: km/l, mi/l or mpg for liquid fuels; km/kg or mi/kg for CNG. */
    fun mileage(v: Double, fuel: FuelType) =
        if (fuel == FuelType.CNG) oneDecimal.format(Units.dist(v)) + " " + Units.distLabel + "/kg" else kmpl(v)
    fun kmpl(v: Double) = kmplShown(Units.eff(v))
    /** Mileage already in the shown unit (chart data). */
    fun kmplShown(v: Double) = oneDecimal.format(v) + " " + Units.effLabel
    /** Mileage already in shown units (chart data), CNG as distance per kg. */
    fun mileageShown(v: Double, fuel: FuelType) = if (fuel == FuelType.CNG) oneDecimal.format(v) + " " + Units.distLabel + "/kg" else kmplShown(v)
    fun perKm(symbol: String, v: Double) = symbol + litreFmt.format(Units.perDist(v)) + "/" + Units.distLabel
    /** A distance for a text field, in the shown unit. */
    fun inputDist(km: Double, decimals: Int = 1): String =
        input(Units.dist(km), decimals).also { if (Units.miles) remember("d", it, km) }
    /**
     * A distance typed in the shown unit, back to km. In miles, a field left exactly as it was filled
     * returns the stored km itself, so opening and saving an old entry never shifts it by rounding.
     */
    fun parseDist(text: String): Double? {
        val v = parse(text) ?: return null
        if (Units.miles) recall("d", text)?.let { return it }
        return Units.toKm(v)
    }
    /** A volume in litres for a text field, in the shown unit; and back. Same exactness as distances. */
    // CNG is in kg whatever the volume unit, so it passes through unconverted.
    fun inputVol(litres: Double, decimals: Int = 2, fuel: FuelType = FuelType.PETROL): String =
        if (fuel == FuelType.CNG) input(litres, decimals)
        else input(Units.vol(litres), decimals).also { if (Units.gallons) remember("v", it, litres) }
    fun parseVol(text: String, fuel: FuelType = FuelType.PETROL): Double? {
        val v = parse(text) ?: return null
        if (fuel == FuelType.CNG) return v
        if (Units.gallons) recall("v", text)?.let { return it }
        return Units.toLitres(v)
    }
    /** A price per litre for a text field, per shown volume; and back. */
    fun inputPrice(perLitre: Double, decimals: Int = 2, fuel: FuelType = FuelType.PETROL): String =
        if (fuel == FuelType.CNG) input(perLitre, decimals)
        else input(Units.pricePerUnit(perLitre), decimals).also { if (Units.gallons) remember("p", it, perLitre) }
    fun parsePrice(text: String, fuel: FuelType = FuelType.PETROL): Double? {
        val v = parse(text) ?: return null
        if (fuel == FuelType.CNG) return v
        if (Units.gallons) recall("p", text)?.let { return it }
        return Units.toPricePerLitre(v)
    }

    // Converted values put into fields, so a field left untouched gives back the stored value exactly.
    private val shown = object : LinkedHashMap<String, Double>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Double>?) = size > 64
    }
    private fun remember(kind: String, text: String, stored: Double) = synchronized(shown) { shown["$kind|$text"] = stored }
    private fun recall(kind: String, text: String): Double? = synchronized(shown) { shown["$kind|${text.trim()}"] }

    /** Number for a text field: no grouping, at most [decimals] places, no trailing zeros. */
    fun input(v: Double, decimals: Int = 2): String =
        BigDecimal(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** Parses user input, accepting a comma as the decimal separator. */
    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()
}
