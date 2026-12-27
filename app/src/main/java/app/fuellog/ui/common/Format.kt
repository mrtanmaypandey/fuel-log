package app.fuellog.ui.common

import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Vehicle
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
    fun price(symbol: String, v: Double, fuel: FuelType) = symbol + litreFmt.format(v) + "/" + fuel.unit
    fun km(v: Double) = kmFmt.format(v) + " km"
    /** Whole km, for estimates and averages where a decimal is false precision. */
    fun kmWhole(v: Double) = DecimalFormat("#,##0", symbols).format(v) + " km"
    fun moneyWhole(symbol: String, v: Double) = symbol + DecimalFormat("#,##0", symbols).format(v)
    fun kmPlain(v: Double): String = kmFmt.format(v)
    fun quantity(v: Double, fuel: FuelType) = litreFmt.format(v) + " " + fuel.unit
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

    fun mileage(v: Double, fuel: FuelType) = oneDecimal.format(v) + if (fuel == FuelType.CNG) " km/kg" else " km/l"
    fun perKm(symbol: String, v: Double) = symbol + litreFmt.format(v) + "/km"

    /** Number for a text field: no grouping, at most [decimals] places, no trailing zeros. */
    fun input(v: Double, decimals: Int = 2): String =
        BigDecimal(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** Parses user input, accepting a comma as the decimal separator. */
    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()
}
